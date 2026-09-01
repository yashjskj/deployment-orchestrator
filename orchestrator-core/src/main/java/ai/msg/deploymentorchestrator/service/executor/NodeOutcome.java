package ai.msg.deploymentorchestrator.service.executor;

/**
 * What one node execution produced.
 *
 * @param success     whether the node passed
 * @param request     what was actually sent, after placeholder substitution — the resolved build
 *                    parameters, curl command line, or SQL. Recorded so a run can be explained
 *                    later without re-deriving it from the definition.
 * @param response    what came back: result rows, HTTP status and body, Jenkins result and console tail
 * @param error       the failure reason, null on success
 * @param externalRef the build url / jdbc target / request url that identifies the side effect
 */
public record NodeOutcome(boolean success, String request, String response, String error, String externalRef) {

    public static NodeOutcome ok(String request, String response, String externalRef) {
        return new NodeOutcome(true, request, response, null, externalRef);
    }

    public static NodeOutcome failed(String request, String response, String error, String externalRef) {
        return new NodeOutcome(false, request, response, error, externalRef);
    }
}
