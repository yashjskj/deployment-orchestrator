package ai.msg.deploymentorchestrator.exception;

/** Maps to HTTP 403 — authenticated, but the caller's role does not allow this. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
