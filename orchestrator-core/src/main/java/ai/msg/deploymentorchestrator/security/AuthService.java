package ai.msg.deploymentorchestrator.security;

import ai.msg.deploymentorchestrator.exception.ForbiddenException;
import ai.msg.deploymentorchestrator.helpers.AuditService;
import ai.msg.deploymentorchestrator.helpers.UserHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.LoginResponse;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.AppUserEntity;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Service;

import java.util.Optional;


/**
 * Turns a verified Google identity into a session.
 *
 * Two gates, both required: the Google token has to verify (and be on an allowed domain), and
 * there has to be an enabled {@code app_user} row. A valid Google account with no row gets a 403
 * with a message that says so, rather than a silent generic failure — the operator's next step is
 * to be added to the list, and hiding that wastes their time.
 */
@RequiredArgsConstructor
@Service
public class AuthService {

    private static final Logger log = LogManager.getLogger(AuthService.class);

    private final GoogleIdTokenService googleIdTokenService;

    private final JwtService jwtService;

    private final UserHelper userHelper;

    private final AuditService auditService;

    public LoginResponse loginWithGoogle(String idToken) {
        GoogleIdTokenService.GoogleIdentity identity = googleIdTokenService.verify(idToken);

        AppUserEntity user = userHelper.findByEmail(identity.email())
                .orElseThrow(() -> {
                    log.warn("Login refused for {} — no app_user row", identity.email());
                    return new ForbiddenException(identity.email()
                            + " is not authorised for the deployment orchestrator. "
                            + "Ask a release manager to add you under Access.");
                });

        if (!user.isEnabled()) {
            log.warn("Login refused for {} — account disabled", identity.email());
            throw new ForbiddenException("Your access to the deployment orchestrator is disabled.");
        }

        userHelper.recordLogin(user, identity.name(), identity.pictureUrl());

        AuthUser authUser = AuthUser.builder()
                .id(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .role(user.getRole())
                .build();

        JwtService.IssuedToken issued = jwtService.issue(authUser);
        auditService.record(authUser, "LOGIN", "app_user", user.getEmail(), "role=" + user.getRole());

        return LoginResponse.builder()
                .token(issued.token())
                .expiresAt(issued.expiresAt())
                .user(user.toDto())
                .build();
    }

    /**
     * Re-reads a bearer token's user from the database, so a revoked or demoted account stops
     * working on its next request instead of when its token expires.
     */
    public Optional<AuthUser> resolveActiveUser(String bearerToken) {
        return jwtService.parse(bearerToken)
                .flatMap(claims -> userHelper.findByEmail(claims.getEmail()))
                .filter(AppUserEntity::isEnabled)
                .map(user -> AuthUser.builder()
                        .id(user.getId())
                        .email(user.getEmail())
                        .name(user.getName())
                        .role(user.getRole())
                        .build());
    }
}
