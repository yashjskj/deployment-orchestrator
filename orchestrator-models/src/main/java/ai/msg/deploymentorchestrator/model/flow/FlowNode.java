package ai.msg.deploymentorchestrator.model.flow;

import ai.msg.deploymentorchestrator.model.enums.NodeType;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * One unit of work in a release flow — the thing that gets a status, a duration, and a captured
 * response in the execution view, and the thing a retry restarts from.
 *
 * Exactly one of {@code jenkins} / {@code curl} / {@code dbQuery} is populated, matching
 * {@code type}; MANUAL_GATE nodes carry none of them.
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
public class FlowNode {

    /** Stable within a flow definition. Node executions and retries are keyed on it. */
    private String id;

    private String name;

    /**
     * True while the name is one the designer generated with AI rather than one a person typed.
     * Such a name is regenerated when the node's details change; typing a name clears the flag
     * and the name is left alone from then on.
     */
    private boolean autoNamed = false;

    private NodeType type;

    private JenkinsSpec jenkins;

    private CurlSpec curl;

    private DbQuerySpec dbQuery;

    /**
     * What to do instead of this node when the release is rolled back. Only nodes that
     * actually succeeded contribute their rollback node, and they run in reverse order.
     */
    private FlowNode rollback;

    /** Skipped entirely (kept in the definition so it can be switched back on). */
    private boolean enabled = true;

    /** A failure here is recorded but does not halt the flow. */
    private boolean continueOnFailure = false;

    /** Automatic re-attempts before the node is called failed. */
    private int maxRetries = 0;

    /** 0 means "use the per-node-type default from orchestrator.execution.*". */
    private int timeoutSeconds = 0;
}
