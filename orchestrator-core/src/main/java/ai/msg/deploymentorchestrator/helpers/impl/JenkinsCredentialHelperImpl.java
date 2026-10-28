package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.config.AuthConfig;
import ai.msg.deploymentorchestrator.config.JenkinsConfig;
import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.exception.JenkinsTokenException;
import ai.msg.deploymentorchestrator.exception.JenkinsTokenException.Reason;
import ai.msg.deploymentorchestrator.helpers.AuditService;
import ai.msg.deploymentorchestrator.helpers.JenkinsCredentialHelper;
import ai.msg.deploymentorchestrator.helpers.JenkinsCredentials;
import ai.msg.deploymentorchestrator.helpers.JenkinsHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.JenkinsTokenStatusDto;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.UserJenkinsTokenEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.UserJenkinsTokenRepository;
import ai.msg.deploymentorchestrator.util.TokenCipher;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Locale;
import java.util.function.Function;


@RequiredArgsConstructor
@Component
public class JenkinsCredentialHelperImpl implements JenkinsCredentialHelper {

    private static final Logger log = LogManager.getLogger(JenkinsCredentialHelperImpl.class);

    private static final int MAX_ERROR_CHARS = 500;

    private final UserJenkinsTokenRepository tokenRepository;

    private final JenkinsHelper jenkinsHelper;

    private final JenkinsConfig jenkinsConfig;

    private final AuthConfig authConfig;

    private final AuditService auditService;

    public JenkinsTokenStatusDto status(String email) {
        String username = normalize(email);
        JenkinsTokenStatusDto.JenkinsTokenStatusDtoBuilder status = JenkinsTokenStatusDto.builder()
                .username(username)
                .jenkinsUrl(jenkinsConfig.baseUrl());
        return tokenRepository.findById(username)
                .map(entity -> status
                        .configured(true)
                        .valid(entity.isValid())
                        .lastError(entity.getLastError())
                        .verifiedAt(entity.getVerifiedAt())
                        .updatedAt(entity.getUpdatedAt())
                        .build())
                .orElseGet(() -> status.configured(false).valid(false).build());
    }

    public JenkinsTokenStatusDto save(String email, String token, AuthUser actor) {
        String username = normalize(email);
        String trimmed = token == null ? "" : token.trim();
        if (trimmed.isEmpty()) throw new BadRequestException("Paste your Jenkins API token");

        JenkinsCredentials credentials = new JenkinsCredentials(username, trimmed);
        try {
            jenkinsHelper.verify(credentials);
        }
        catch (JenkinsTokenException e) {
            throw new BadRequestException("Jenkins did not accept this token for " + username
                    + ". Check it was generated while signed in to Jenkins as " + username + ".");
        }
        catch (Exception e) {
            throw new BadRequestException("Could not reach Jenkins at " + jenkinsConfig.baseUrl()
                    + " to check the token: " + e.getMessage());
        }

        Instant now = Instant.now();
        UserJenkinsTokenEntity entity = tokenRepository.findById(username)
                .orElseGet(() -> UserJenkinsTokenEntity.builder().email(username).createdAt(now).build());
        entity.setTokenCiphertext(cipher().encrypt(trimmed));
        entity.setValid(true);
        entity.setLastError(null);
        entity.setVerifiedAt(now);
        entity.setUpdatedAt(now);
        tokenRepository.save(entity);

        auditService.record(actor, "JENKINS_TOKEN_SAVE", "user_jenkins_token", username, null);
        log.info("Jenkins token saved and verified for {}", username);
        return status(username);
    }

    public void delete(String email, AuthUser actor) {
        String username = normalize(email);
        if (!tokenRepository.existsById(username)) return;
        tokenRepository.deleteById(username);
        auditService.record(actor, "JENKINS_TOKEN_DELETE", "user_jenkins_token", username, null);
        log.info("Jenkins token removed for {}", username);
    }

    public JenkinsCredentials require(String email) {
        String username = normalize(email);
        UserJenkinsTokenEntity entity = tokenRepository.findById(username)
                .orElseThrow(() -> new JenkinsTokenException(Reason.JENKINS_TOKEN_MISSING, username,
                        "No Jenkins API token is saved for " + username
                                + ". Add yours under \"Jenkins token\" and try again."));
        if (!entity.isValid()) {
            throw new JenkinsTokenException(Reason.JENKINS_TOKEN_INVALID, username,
                    "The Jenkins API token saved for " + username + " no longer works"
                            + (entity.getLastError() == null ? "" : " (" + entity.getLastError() + ")")
                            + ". Update it and try again.");
        }
        try {
            return new JenkinsCredentials(username, cipher().decrypt(entity.getTokenCiphertext()));
        }
        catch (IllegalStateException e) {
            // The encryption key changed under it. The token itself may be fine, but it cannot be
            // read back, so it is as good as missing — ask for it again.
            markInvalid(username, "it could not be decrypted — the server's token key changed");
            throw new JenkinsTokenException(Reason.JENKINS_TOKEN_INVALID, username,
                    "The Jenkins API token saved for " + username + " can no longer be read. Enter it again.");
        }
    }

    public void markInvalid(String email, String reason) {
        String username = normalize(email);
        tokenRepository.findById(username).ifPresent(entity -> {
            entity.setValid(false);
            entity.setLastError(reason == null ? null
                    : reason.length() <= MAX_ERROR_CHARS ? reason : reason.substring(0, MAX_ERROR_CHARS));
            entity.setUpdatedAt(Instant.now());
            tokenRepository.save(entity);
            log.warn("Jenkins token for {} marked invalid: {}", username, reason);
        });
    }

    public <T> T call(String email, Function<JenkinsCredentials, T> call) {
        JenkinsCredentials credentials = require(email);
        try {
            return call.apply(credentials);
        }
        catch (JenkinsTokenException e) {
            if (e.getReason() == Reason.JENKINS_TOKEN_INVALID) {
                markInvalid(credentials.username(), "Jenkins answered HTTP 401");
            }
            throw e;
        }
    }

    private TokenCipher cipher() {
        return new TokenCipher(authConfig.jenkinsTokenKeyOrJwtSecret());
    }

    private String normalize(String email) {
        if (email == null || email.isBlank()) {
            throw new JenkinsTokenException(Reason.JENKINS_TOKEN_MISSING, email,
                    "No user to run Jenkins calls as");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
