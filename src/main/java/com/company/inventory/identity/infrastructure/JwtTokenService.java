package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.AbstractDeserializer;
import io.jsonwebtoken.io.AbstractSerializer;
import io.jsonwebtoken.io.Deserializer;
import io.jsonwebtoken.io.Serializer;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
class JwtTokenService {

    private static final String CLAIM_TOKEN_TYPE = "token_type";
    private static final String CLAIM_ACTOR_TYPE = "actor_type";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_FULL_NAME = "full_name";
    private static final String CLAIM_SESSION_ID = "session_id";
    private static final String CLAIM_COMPANY_ID = "company_id";
    private static final String ACCESS_TOKEN_TYPE = "ACCESS";

    private final SecretKey signingKey;
    private final SecurityProperties.JwtProperties jwtProperties;
    private final Serializer<Map<String, ?>> serializer;
    private final Deserializer<Map<String, ?>> deserializer;

    JwtTokenService(SecurityProperties securityProperties, ObjectMapper objectMapper) {
        this.jwtProperties = securityProperties.jwt();
        byte[] keyBytes = jwtProperties.secret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("app.security.jwt.secret must be at least 32 bytes (256 bits)");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.serializer = new AbstractSerializer<>() {
            @Override
            protected void doSerialize(Map<String, ?> map, OutputStream out) throws Exception {
                out.write(objectMapper.writeValueAsBytes(map));
            }
        };
        this.deserializer = new AbstractDeserializer<>() {
            @Override
            protected Map<String, ?> doDeserialize(Reader reader) {
                return objectMapper.readValue(reader, new TypeReference<LinkedHashMap<String, Object>>() {
                });
            }
        };
    }

    String generateAccessToken(
            String principalType,
            UUID principalId,
            String email,
            String fullName,
            UUID sessionId,
            UUID activeCompanyId,
            Instant issuedAt
    ) {
        Instant expiresAt = issuedAt.plusSeconds(jwtProperties.accessTokenTtlSeconds());
        var builder = Jwts.builder()
                .json(serializer)
                .id(UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .subject(principalId.toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim(CLAIM_TOKEN_TYPE, ACCESS_TOKEN_TYPE)
                .claim(CLAIM_ACTOR_TYPE, principalType)
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_FULL_NAME, fullName)
                .claim(CLAIM_SESSION_ID, sessionId.toString());

        if (activeCompanyId != null) {
            builder.claim(CLAIM_COMPANY_ID, activeCompanyId.toString());
        }

        return builder.signWith(signingKey, Jwts.SIG.HS256).compact();
    }

    ParsedAccessToken parseAndValidate(String rawToken) {
        try {
            Claims claims = Jwts.parser()
                    .json(deserializer)
                    .verifyWith(signingKey)
                    .requireIssuer(jwtProperties.issuer())
                    .clockSkewSeconds(jwtProperties.clockSkewSeconds())
                    .build()
                    .parseSignedClaims(rawToken)
                    .getPayload();

            String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);
            if (!ACCESS_TOKEN_TYPE.equals(tokenType)) {
                throw new UnauthorizedException("INVALID_TOKEN", "Unsupported token type");
            }

            UUID principalId = UUID.fromString(claims.getSubject());
            String actorType = claims.get(CLAIM_ACTOR_TYPE, String.class);
            String email = claims.get(CLAIM_EMAIL, String.class);
            String fullName = claims.get(CLAIM_FULL_NAME, String.class);
            UUID sessionId = UUID.fromString(claims.get(CLAIM_SESSION_ID, String.class));
            String rawCompanyId = claims.get(CLAIM_COMPANY_ID, String.class);
            UUID companyId = rawCompanyId != null && !rawCompanyId.isBlank() ? UUID.fromString(rawCompanyId) : null;

            return new ParsedAccessToken(principalId, actorType, email, fullName, sessionId, companyId);
        } catch (ExpiredJwtException ex) {
            throw new UnauthorizedException("TOKEN_EXPIRED", "Access token has expired");
        } catch (UnauthorizedException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new UnauthorizedException("INVALID_TOKEN", "Access token is invalid");
        }
    }

    record ParsedAccessToken(
            UUID principalId,
            String actorType,
            String email,
            String fullName,
            UUID sessionId,
            UUID companyId
    ) {
    }
}

