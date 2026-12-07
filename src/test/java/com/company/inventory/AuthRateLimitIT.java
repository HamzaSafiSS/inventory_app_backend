package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.testing.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies IP-level rate limiting against PostgreSQL for credential-stuffing defense (HTTP 429).
 */
@PostgresIntegrationTest
@TestPropertySource(properties = {
        "app.security.rate-limit.auth-requests-per-minute-per-ip=3"
})
class AuthRateLimitIT {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void blocksExcessiveLoginAttemptsFromSameIpWithTooManyRequests() throws Exception {
        String ip = "198.51.100." + (10 + Math.abs(UUID.randomUUID().hashCode()) % 200);
        String body = "{\"email\":\"nobody@acme.et\",\"password\":\"WrongPass!2026\"}";

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .with(req -> {
                            req.setRemoteAddr(ip);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("RATE_LIMIT_EXCEEDED"));
    }
}

