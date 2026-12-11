package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.config.JwtService;
import com.PriceIQ.PriceIQ.dto.request.LoginRequest;
import com.PriceIQ.PriceIQ.dto.request.RegisterRequest;
import com.PriceIQ.PriceIQ.dto.response.AuthResponse;
import com.PriceIQ.PriceIQ.entity.RefreshToken;
import com.PriceIQ.PriceIQ.entity.Role;
import com.PriceIQ.PriceIQ.entity.User;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.repository.RefreshTokenRepository;
import com.PriceIQ.PriceIQ.repository.UserRepository;
import com.PriceIQ.PriceIQ.security.CustomUserDetailsService;
import com.PriceIQ.PriceIQ.service.AuthService;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final CustomUserDetailsService customUserDetailsService;

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new InvalidRequestException("Email already exists");
        }

        User user = User.builder()
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build();

        userRepository.save(user);
        return issueTokensForUser(user);
    }

    @Override
    @Transactional
    public AuthResponse login(LoginRequest request) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            request.getEmail(),
                            request.getPassword()));
        } catch (BadCredentialsException e) {
            throw new InvalidRequestException("Invalid email or password");
        }

        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new InvalidRequestException("Invalid credentials"));

        return issueTokensForUser(user);
    }

    @Override
    @Transactional(noRollbackFor = InvalidRequestException.class)
    public AuthResponse refreshToken(String refreshToken) {
        String token = extractBearerToken(refreshToken);

        String email;
        try {
            email = jwtService.extractUsername(token);
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidRequestException("Invalid or expired refresh token");
        }

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new InvalidRequestException("User not found"));

        UserDetails userDetails = customUserDetailsService.loadUserByUsername(user.getEmail());

        boolean validJwt;
        try {
            validJwt = jwtService.isRefreshTokenValid(token, userDetails);
        } catch (JwtException | IllegalArgumentException e) {
            validJwt = false;
        }
        if (!validJwt) {
            throw new InvalidRequestException("Invalid or expired refresh token");
        }

        String tokenHash = sha256Hex(token);
        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidRequestException("Refresh token not recognized"));

        if (stored.isRevoked()) {
            // Reuse of a rotated/revoked refresh token: revoke entire active token family for this user
            refreshTokenRepository.revokeAllActiveByUserId(user.getId());
            throw new InvalidRequestException("Refresh token has been revoked");
        }

        if (stored.getExpiresAt().isBefore(LocalDateTime.now())) {
            stored.setRevoked(true);
            refreshTokenRepository.save(stored);
            throw new InvalidRequestException("Refresh token has expired");
        }

        String newAccessToken = jwtService.generateToken(userDetails);
        String newRefreshToken = jwtService.generateRefreshToken(userDetails);
        String newRefreshHash = sha256Hex(newRefreshToken);

        stored.setRevoked(true);
        stored.setReplacedByHash(newRefreshHash);
        refreshTokenRepository.save(stored);

        saveRefreshToken(user, newRefreshHash);

        return AuthResponse.builder()
                .accessToken(newAccessToken)
                .refreshToken(newRefreshToken)
                .userId(user.getId())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .email(user.getEmail())
                .role(user.getRole())
                .build();
    }

    @Override
    @Transactional
    public AuthResponse createAdmin(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new InvalidRequestException("Email already exists");
        }

        User user = User.builder()
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .role(Role.ADMIN)
                .enabled(true)
                .accountNonLocked(true)
                .build();

        userRepository.save(user);
        return issueTokensForUser(user);
    }

    @Override
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        String token = extractBearerToken(refreshToken);
        String tokenHash = sha256Hex(token);
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(stored -> {
            stored.setRevoked(true);
            refreshTokenRepository.save(stored);
        });
    }

    private AuthResponse issueTokensForUser(User user) {
        UserDetails userDetails = customUserDetailsService.loadUserByUsername(user.getEmail());
        String accessToken = jwtService.generateToken(userDetails);
        String refreshToken = jwtService.generateRefreshToken(userDetails);
        saveRefreshToken(user, sha256Hex(refreshToken));

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .userId(user.getId())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .email(user.getEmail())
                .role(user.getRole())
                .build();
    }

    private void saveRefreshToken(User user, String tokenHash) {
        LocalDateTime expiresAt = LocalDateTime.now()
                .plusNanos(jwtService.getRefreshExpirationMs() * 1_000_000L);
        refreshTokenRepository.save(RefreshToken.builder()
                .tokenHash(tokenHash)
                .user(user)
                .expiresAt(expiresAt)
                .revoked(false)
                .build());
    }

    private String extractBearerToken(String header) {
        if (header == null || header.isBlank()) {
            throw new InvalidRequestException("Refresh token is required");
        }
        String token = header.startsWith("Bearer ") ? header.substring(7).trim() : header.trim();
        if (token.isEmpty()) {
            throw new InvalidRequestException("Refresh token is required");
        }
        return token;
    }

    private String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
