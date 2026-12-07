package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.AbstractSerializer;
import io.jsonwebtoken.security.Keys;
import com.company.inventory.common.exception.UnauthorizedException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final SecurityProperties properties = SecurityTestFixtures.defaultSecurityProperties();
    private final JwtTokenService jwtTokenService = new JwtTokenService(properties, jsonMapper);

    @Test
    void generatesAndValidatesAccessTokenClaims() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID companyId = UUID.randomUUID();

        String jwt = jwtTokenService.generateAccessToken(
                "INTERNAL_USER",
                userId,
                "user@acme.et",
                "Test User",
                sessionId,
                companyId,
                Instant.now()
        );

        JwtTokenService.ParsedAccessToken parsed = jwtTokenService.parseAndValidate(jwt);
        assertThat(parsed.principalId()).isEqualTo(userId);
        assertThat(parsed.actorType()).isEqualTo("INTERNAL_USER");
        assertThat(parsed.email()).isEqualTo("user@acme.et");
        assertThat(parsed.fullName()).isEqualTo("Test User");
        assertThat(parsed.sessionId()).isEqualTo(sessionId);
        assertThat(parsed.companyId()).isEqualTo(companyId);
    }

    @Test
    void rejectsExpiredAndTamperedAndWrongTypeTokens() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Instant pastIssued = Instant.now().minusSeconds(3600);

        String expired = jwtTokenService.generateAccessToken(
                "INTERNAL_USER", userId, "u@acme.et", "U", sessionId, null, pastIssued
        );
        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(expired))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("expired");

        String valid = jwtTokenService.generateAccessToken(
                "INTERNAL_USER", userId, "u@acme.et", "U", sessionId, null, Instant.now()
        );
        String tampered = valid.substring(0, valid.length() - 4) + "AAAA";
        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(tampered))
                .isInstanceOf(UnauthorizedException.class);

        String wrongTypeJwt = Jwts.builder()
                .json(new AbstractSerializer<Map<String, ?>>() {
                    @Override
                    protected void doSerialize(Map<String, ?> map, OutputStream out) throws Exception {
                        out.write(jsonMapper.writeValueAsBytes(map));
                    }
                })
                .issuer(properties.jwt().issuer())
                .subject(userId.toString())
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim("token_type", "REFRESH")
                .claim("actor_type", "INTERNAL_USER")
                .claim("session_id", sessionId.toString())
                .signWith(Keys.hmacShaKeyFor(properties.jwt().secret().getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> jwtTokenService.parseAndValidate(wrongTypeJwt))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsShortSigningSecretsAtStartup() {
        SecurityProperties weakProps = new SecurityProperties(
                new SecurityProperties.JwtProperties("issuer", "too-short-secret", 900, 604800, 30),
                properties.cookie(),
                properties.password(),
                properties.lockout(),
                properties.rateLimit(),
                properties.tokenTtl(),
                false
        );

        assertThatThrownBy(() -> new JwtTokenService(weakProps, jsonMapper))
                .isInstanceOf(IllegalStateException.class);
    }
}

