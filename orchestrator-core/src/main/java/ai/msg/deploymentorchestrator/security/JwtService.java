package ai.msg.deploymentorchestrator.security;

import ai.msg.deploymentorchestrator.config.AuthConfig;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.enums.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;


/**
 * Issues and validates the session token the frontend sends as a bearer.
 *
 * The role is a claim, but every request still re-reads the user from the database before acting
 * (see JwtAuthenticationFilter) — a token minted while somebody was a release manager must stop
 * conferring that the moment their row changes, and a 12-hour token would otherwise outlive a
 * revocation by half a day.
 */
@RequiredArgsConstructor
@Service
public class JwtService {

    private static final Logger log = LogManager.getLogger(JwtService.class);

    private static final String CLAIM_ROLE = "role";

    private static final String CLAIM_NAME = "name";

    private static final String CLAIM_USER_ID = "uid";

    private final AuthConfig authConfig;

    private volatile SecretKey signingKey;

    @PostConstruct
    void init() {
        if (!authConfig.hasUsableSecret()) {
            log.error("orchestrator.auth.jwt.secret is missing or shorter than 32 bytes — "
                    + "logins will be refused. Set it in central config.");
            return;
        }
        signingKey = new SecretKeySpec(authConfig.getJwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public boolean isConfigured() {
        return signingKey != null;
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }

    public IssuedToken issue(AuthUser user) {
        SecretKey key = signingKey;
        if (key == null) throw new IllegalStateException("JWT signing key is not configured");

        Instant now = Instant.now();
        Instant expiry = now.plus(Duration.ofMinutes(Math.max(1, authConfig.getJwtTtlMinutes())));

        String token = Jwts.builder()
                .issuer(authConfig.getJwtIssuer())
                .subject(user.getEmail())
                .claim(CLAIM_ROLE, user.getRole() == null ? null : user.getRole().name())
                .claim(CLAIM_NAME, user.getName())
                .claim(CLAIM_USER_ID, user.getId())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(key)
                .compact();
        return new IssuedToken(token, expiry);
    }

    /** Parses and verifies a bearer token; empty when it is absent, malformed, expired or forged. */
    public Optional<AuthUser> parse(String token) {
        SecretKey key = signingKey;
        if (key == null || token == null || token.isBlank()) return Optional.empty();

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(authConfig.getJwtIssuer())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            String roleName = claims.get(CLAIM_ROLE, String.class);
            Number userId = claims.get(CLAIM_USER_ID, Number.class);
            return Optional.of(AuthUser.builder()
                    .id(userId == null ? null : userId.longValue())
                    .email(claims.getSubject())
                    .name(claims.get(CLAIM_NAME, String.class))
                    .role(roleName == null ? null : UserRole.valueOf(roleName))
                    .build());
        }
        catch (JwtException | IllegalArgumentException e) {
            log.debug("Rejected session token: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
