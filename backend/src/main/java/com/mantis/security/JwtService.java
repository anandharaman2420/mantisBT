package com.mantis.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

@Service
public class JwtService {
    private final SecretKey key;
    private final long expiryMillis;

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.expiry-minutes}") long expiryMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiryMillis = expiryMinutes * 60_000L;
    }

    public String generate(String username) {
        return generate(username, null);
    }

    public String generate(String username, Long organizationId) {
        Date now = new Date();
        var builder = Jwts.builder().subject(username).issuedAt(now)
                .expiration(new Date(now.getTime() + expiryMillis));
        if (organizationId != null) builder.claim("organizationId", organizationId);
        return builder.signWith(key).compact();
    }

    /** @return the username if the token is valid */
    public Optional<String> validate(String token) {
        return validateIdentity(token).map(Identity::username);
    }

    public Optional<Identity> validateIdentity(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            String username = c.getSubject();
            if (username == null || username.isBlank()) return Optional.empty();
            Object claim = c.get("organizationId");
            if (claim == null) return Optional.of(new Identity(username, null));
            if (!(claim instanceof Number number)) return Optional.empty();
            long organizationId = number.longValue();
            if (organizationId <= 0 || number.doubleValue() != organizationId) return Optional.empty();
            return Optional.of(new Identity(username, organizationId));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public record Identity(String username, Long organizationId) {}
}
