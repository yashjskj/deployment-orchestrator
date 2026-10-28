package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.JenkinsTokenStatusDto;

import java.util.function.Function;


/**
 * Per-user Jenkins API tokens.
 *
 * Every Jenkins call is made as a person — the signed-in user for designer calls, the user a run
 * is running as for build triggers — with their sign-in email as the Jenkins username. There is no
 * shared service credential to fall back to, by design: Jenkins then enforces each person's own
 * permissions and shows who started each build.
 */
public interface JenkinsCredentialHelper {

    JenkinsTokenStatusDto status(String email);

    /**
     * Checks the token against Jenkins first and stores it only if Jenkins accepts it, so a typo
     * is reported now rather than at the first deploy that needs it.
     */
    JenkinsTokenStatusDto save(String email, String token, AuthUser actor);

    void delete(String email, AuthUser actor);

    /**
     * The usable credential for a user.
     *
     * @throws ai.msg.deploymentorchestrator.exception.JenkinsTokenException when none is saved, or
     *         the saved one was rejected by Jenkins or can no longer be decrypted
     */
    JenkinsCredentials require(String email);

    /** Records that Jenkins rejected the user's token, so the UI asks for a new one. */
    void markInvalid(String email, String reason);

    /**
     * Runs a Jenkins call with the user's credential, and marks the token invalid when the call
     * fails because Jenkins rejected it. The exception is rethrown either way.
     */
    <T> T call(String email, Function<JenkinsCredentials, T> call);
}
