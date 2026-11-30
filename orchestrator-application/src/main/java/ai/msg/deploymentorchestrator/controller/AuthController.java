package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.config.AuthConfig;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.GoogleLoginRequest;
import ai.msg.deploymentorchestrator.model.dto.LoginResponse;
import ai.msg.deploymentorchestrator.security.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;


/** Google sign-in and "who am I". */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LogManager.getLogger(AuthController.class);

    private final AuthService authService;

    private final AuthConfig authConfig;

    /**
     * The OAuth client id the browser needs to render the Google button.
     *
     * Deliberately public and deliberately server-supplied: a client id is not a secret, and
     * serving it from here means the frontend bundle is environment-agnostic — the same image runs
     * in qa and prod against different Google clients with no rebuild.
     */
    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of(
                "googleClientId", authConfig.getGoogleClientId(),
                "allowedDomains", authConfig.getAllowedDomains(),
                "localUserEmail", authConfig.getLocalUserEmail());
    }

    @PostMapping("/google")
    public LoginResponse loginWithGoogle(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.loginWithGoogle(request.getIdToken());
    }

    /** Confirms a stored token is still good and returns the caller's current role. */
    @GetMapping("/me")
    public AuthUser me(@AuthenticationPrincipal AuthUser user) {
        return user;
    }
}
