package ai.msg.deploymentorchestrator.exception;

/** Maps to HTTP 502 — a service this one depends on failed or answered with nothing usable. */
public class UpstreamException extends RuntimeException {

    public UpstreamException(String message) {
        super(message);
    }
}
