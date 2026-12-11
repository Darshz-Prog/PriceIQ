package com.PriceIQ.PriceIQ.security;

import com.PriceIQ.PriceIQ.config.AuthRateLimitFilter;
import com.PriceIQ.PriceIQ.config.JwtService;
import com.PriceIQ.PriceIQ.dto.request.RegisterRequest;
import com.PriceIQ.PriceIQ.dto.response.AuthResponse;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.service.AuthService;
import com.PriceIQ.PriceIQ.service.KafkaProducerService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthSecurityHardeningTest {

    @Autowired private AuthService authService;
    @Autowired private MockMvc mockMvc;

    @MockitoBean
    private KafkaProducerService kafkaProducerService;

    @Test
    void refreshTokenRotation_RotatesTokenAndRevokesFamilyOnReuse() {
        String email = "rot_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFirstName("Rot");
        reg.setLastName("User");
        reg.setEmail(email);
        reg.setPassword("Password123!");

        AuthResponse initial = authService.register(reg);
        assertNotNull(initial.getAccessToken());
        assertNotNull(initial.getRefreshToken());

        // First refresh rotates token
        AuthResponse rotated = authService.refreshToken("Bearer " + initial.getRefreshToken());
        assertNotNull(rotated.getAccessToken());
        assertNotNull(rotated.getRefreshToken());
        assertNotEquals(initial.getRefreshToken(), rotated.getRefreshToken(),
                "Refresh token must be rotated on use");

        // Reusing the already-rotated refresh token must fail AND revoke the replacement token
        assertThrows(InvalidRequestException.class,
                () -> authService.refreshToken("Bearer " + initial.getRefreshToken()));

        assertThrows(InvalidRequestException.class,
                () -> authService.refreshToken("Bearer " + rotated.getRefreshToken()),
                "Replacement token in family must be revoked after reuse detection");
    }

    @Test
    void refreshTokenCannotAccessProtectedEndpoints_AndAccessTokenCannotRefresh() throws Exception {
        String email = "type_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFirstName("Type");
        reg.setLastName("User");
        reg.setEmail(email);
        reg.setPassword("Password123!");

        AuthResponse auth = authService.register(reg);

        // Using refresh token as Bearer on protected endpoint must be rejected (401)
        mockMvc.perform(get("/api/v1/products")
                        .header("Authorization", "Bearer " + auth.getRefreshToken()))
                .andExpect(status().isUnauthorized());

        // Using access token on /refresh-token must be rejected (400)
        mockMvc.perform(post("/api/v1/auth/refresh-token")
                        .header("Authorization", "Bearer " + auth.getAccessToken()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void logout_RevokesRefreshToken() throws Exception {
        String email = "logout_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFirstName("Logout");
        reg.setLastName("User");
        reg.setEmail(email);
        reg.setPassword("Password123!");

        AuthResponse auth = authService.register(reg);

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + auth.getRefreshToken()))
                .andExpect(status().isNoContent());

        assertThrows(InvalidRequestException.class,
                () -> authService.refreshToken("Bearer " + auth.getRefreshToken()));
    }

    @Test
    void authRateLimitFilter_Returns429WhenLimitExceeded() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter();
        ReflectionTestUtils.setField(filter, "enabled", true);
        ReflectionTestUtils.setField(filter, "maxRequests", 3);
        ReflectionTestUtils.setField(filter, "windowSeconds", 60L);

        FilterChain chain = mock(FilterChain.class);
        for (int i = 0; i < 3; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRemoteAddr("10.0.0.42");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertEquals(200, res.getStatus());
        }

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRemoteAddr("10.0.0.42");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, chain);

        assertEquals(429, blockedRes.getStatus());
        assertNotNull(blockedRes.getHeader("Retry-After"));
    }

    @Test
    void jwtService_RejectsBlankOrWeakSecret() {
        JwtService jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secretKey", "too-short");
        assertThrows(IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(jwtService, "validateSecret"));

        ReflectionTestUtils.setField(jwtService, "secretKey", "");
        assertThrows(IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(jwtService, "validateSecret"));
    }

    @Test
    void unknownJsonField_Returns400Not500() throws Exception {
        String email = "badjson_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFirstName("Bad");
        reg.setLastName("Json");
        reg.setEmail(email);
        reg.setPassword("Password123!");
        AuthResponse auth = authService.register(reg);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/cart/add")
                        .header("Authorization", "Bearer " + auth.getAccessToken())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"userId\":999,\"productId\":1,\"quantity\":1}"))
                .andExpect(status().isBadRequest());
    }
}
