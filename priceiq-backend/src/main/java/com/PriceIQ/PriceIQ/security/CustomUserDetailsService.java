package com.PriceIQ.PriceIQ.security;

import com.PriceIQ.PriceIQ.entity.User;
import com.PriceIQ.PriceIQ.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private static final int MAX_CACHE_ENTRIES = 10_000;

    /**
     * Stores plain fields rather than a {@link UserDetails} instance. Spring Security calls
     * {@code eraseCredentials()} on the returned details after a successful authentication,
     * which nulls the password. Caching the instance meant every later login read an empty
     * password. Rebuilding the details per call keeps the cache usable.
     */
    private record CachedUser(
            String email,
            String password,
            List<GrantedAuthority> authorities,
            long expiresAtMs) {

        UserDetails toUserDetails() {
            return new org.springframework.security.core.userdetails.User(
                    email,
                    password,
                    authorities);
        }
    }

    private final UserRepository userRepository;
    private final ConcurrentHashMap<String, CachedUser> cache = new ConcurrentHashMap<>();

    @Value("${app.security.user-cache-ttl-seconds:30}")
    private long cacheTtlSeconds = 30L;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        if (cacheTtlSeconds > 0) {
            CachedUser cached = cache.get(email);
            if (cached != null && System.currentTimeMillis() < cached.expiresAtMs()) {
                return cached.toUserDetails();
            }
        }

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found with email: " + email));

        List<GrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
        UserDetails details = new org.springframework.security.core.userdetails.User(
                user.getEmail(),
                user.getPassword(),
                authorities);

        if (cacheTtlSeconds > 0) {
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
            cache.put(email, new CachedUser(
                    user.getEmail(),
                    user.getPassword(),
                    authorities,
                    System.currentTimeMillis() + cacheTtlSeconds * 1000L));
        }

        return details;
    }

    public void evictUser(String email) {
        if (email != null) {
            cache.remove(email);
        }
    }
}
