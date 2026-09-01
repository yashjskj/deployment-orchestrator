package ai.msg.deploymentorchestrator.exception;

/** Maps to HTTP 400 — a malformed or internally inconsistent request. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
