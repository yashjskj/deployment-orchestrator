package ai.msg.deploymentorchestrator.security;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.exception.BadRequestException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * Verifies the Google id_token the browser obtained from Google Identity Services.
 *
 * Verification is done locally against Google's published signing keys (the verifier caches and
 * refreshes them), checking the signature, the expiry, the {@code iss} and — critically — that
 * {@code aud} is *our* client id. Skipping the audience check is the classic mistake here: a token
 * minted for any other application would otherwise be accepted as a login.
 *
 * {@code email_verified} is required too, so an unverified address on a Google account cannot be
 * used to impersonate a real one.
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class GoogleIdTokenService {

    private final OrchestratorProperties props;

    private volatile GoogleIdTokenVerifier verifier;

    /** The identity carried by a verified token. */
    public record GoogleIdentity(String email, String name, String pictureUrl) {
    }

    @PostConstruct
    void init() {
        String clientId = props.getAuth().getGoogle().getClientId();
        if (clientId == null || clientId.isBlank()) {
            log.error("orchestrator.auth.google.client-id is not set — Google sign-in will reject every login");
            return;
        }
        verifier = new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(clientId))
                .build();
        log.info("Google id_token verification configured for client id ending …{}",
                clientId.length() > 8 ? clientId.substring(clientId.length() - 8) : clientId);
    }

    public GoogleIdentity verify(String idToken) {
        GoogleIdTokenVerifier active = verifier;
        if (active == null) {
            throw new BadRequestException("Google sign-in is not configured on this server");
        }

        GoogleIdToken token;
        try {
            token = active.verify(idToken);
        }
        catch (Exception e) {
            log.warn("Google id_token verification errored: {}", e.getMessage());
            throw new BadRequestException("Could not verify the Google sign-in token");
        }
        if (token == null) {
            // Null means the token failed signature, audience, issuer or expiry checks.
            throw new BadRequestException("The Google sign-in token is invalid or has expired");
        }

        GoogleIdToken.Payload payload = token.getPayload();
        if (!Boolean.TRUE.equals(payload.getEmailVerified())) {
            throw new BadRequestException("This Google account has no verified email address");
        }

        String email = payload.getEmail() == null ? "" : payload.getEmail().trim().toLowerCase(Locale.ROOT);
        if (email.isBlank()) {
            throw new BadRequestException("The Google sign-in token carries no email address");
        }
        requireAllowedDomain(email);

        return new GoogleIdentity(email,
                (String) payload.get("name"),
                (String) payload.get("picture"));
    }

    /**
     * Domain check, layered on top of the app_user allow-list. Configuring no domains leaves the
     * DB list as the only gate, which is a deliberate choice rather than an oversight.
     */
    private void requireAllowedDomain(String email) {
        List<String> allowed = props.getAuth().getAllowedDomains();
        if (allowed == null || allowed.isEmpty()) return;

        String domain = email.substring(email.indexOf('@') + 1);
        boolean permitted = allowed.stream()
                .filter(candidate -> candidate != null && !candidate.isBlank())
                .anyMatch(candidate -> candidate.trim().equalsIgnoreCase(domain));
        if (!permitted) {
            throw new BadRequestException("Sign-in is restricted to: " + String.join(", ", allowed));
        }
    }
}
