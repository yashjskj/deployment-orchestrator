package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.List;


/**
 * Google SSO and session-token settings.
 *
 * The signing secret and the OAuth client id arrive from the central config service at startup,
 * so neither lives in git.
 */
@Getter
@Setter
@Configuration
public class AuthConfig implements Serializable {

    /** OAuth 2.0 Web client id; the browser and the backend must agree on it. */
    @Value("${orchestrator.auth.google.client-id:}")
    private String googleClientId;

    /** Identity used by the local no-login dashboard; set it to the matching Jenkins username. */
    @Value("${orchestrator.auth.local-user-email:local@localhost}")
    private String localUserEmail;

    /** HS256 signing key. Must be at least 32 bytes; supply a real one from config. */
    @Value("${orchestrator.auth.jwt.secret:}")
    private String jwtSecret;

    @Value("${orchestrator.auth.jwt.ttl-minutes:720}")
    private int jwtTtlMinutes;

    @Value("${orchestrator.auth.jwt.issuer:deployment-orchestrator}")
    private String jwtIssuer;

    /**
     * Google accounts must belong to one of these domains *and* have a row in {@code app_user}.
     * Blank disables the domain check and leaves the DB list as the only gate.
     */
    @Value("${orchestrator.auth.allowed-domains:netomi.com}")
    private List<String> allowedDomains;

    /**
     * Emails seeded as RELEASE_MANAGER on first startup if {@code app_user} is empty — otherwise
     * nobody could log in to grant anyone else access.
     */
    @Value("${orchestrator.auth.bootstrap-release-managers:}")
    private List<String> bootstrapReleaseManagers;

    /**
     * Encrypts the per-user Jenkins tokens at rest. Blank falls back to the JWT secret, which works
     * but ties the two together: rotating the JWT secret then makes every saved Jenkins token
     * unreadable, and each user is asked for theirs again. Set it separately in real environments.
     */
    @Value("${orchestrator.auth.jenkins-token-key:}")
    private String jenkinsTokenKey;

    /** The key material for Jenkins tokens — the dedicated key, or the JWT secret without one. */
    public String jenkinsTokenKeyOrJwtSecret() {
        return jenkinsTokenKey != null && !jenkinsTokenKey.isBlank() ? jenkinsTokenKey : jwtSecret;
    }

    public boolean hasUsableSecret() {
        return jwtSecret != null && jwtSecret.getBytes(StandardCharsets.UTF_8).length >= 32;
    }
}
