package ai.msg.deploymentorchestrator.exception;

/** Maps to HTTP 409 — the request is well formed but the entity is in the wrong state for it. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
