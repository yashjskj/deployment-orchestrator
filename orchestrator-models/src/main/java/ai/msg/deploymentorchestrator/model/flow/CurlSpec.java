package ai.msg.deploymentorchestrator.model.flow;

import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * An HTTP call written as a curl command line, e.g.
 * {@code curl -s -X POST https://host/api -H 'Content-Type: application/json' -d '{"a":1}'}.
 *
 * The command is tokenized (quote-aware) and handed to the {@code curl} binary directly —
 * never to a shell — so shell metacharacters in a pasted command cannot spawn anything else.
 */
/*
 * Deliberately no @AllArgsConstructor on the flow models.
 *
 * Spring Boot 4 configures Jackson with properties-based constructor detection, so a single
 * argument-taking constructor is treated as the creator. With one present, a JSON object that
 * omits a field gets the JVM default for it instead of the field initializer — which silently
 * turned `enabled`, `waitForCompletion` and `failOnHttpError` to false on every definition that
 * did not spell them out. Leaving the no-args constructor as the only one forces setter binding,
 * so the initializers below are the real defaults.
 */
@Data
@NoArgsConstructor
public class CurlSpec {

    private String command;

    /** Treat a 4xx/5xx HTTP status as a node failure, not just a non-zero curl exit code. */
    private boolean failOnHttpError = true;

    /** Optional substring the response body must contain for the node to pass. */
    private String expectedResponseContains;
}
