package ai.msg.deploymentorchestrator.exception;

import lombok.Getter;


/**
 * The acting user has no usable Jenkins token: none saved, or Jenkins rejected the saved one.
 *
 * Distinct from other failures so the API can answer with a code the UI recognises and respond
 * by asking for a token, instead of only showing the message.
 */
@Getter
public class JenkinsTokenException extends RuntimeException {

    public enum Reason {
        JENKINS_TOKEN_MISSING,
        JENKINS_TOKEN_INVALID
    }

    private final Reason reason;

    private final String email;

    public JenkinsTokenException(Reason reason, String email, String message) {
        super(message);
        this.reason = reason;
        this.email = email;
    }
}
