package ai.msg.deploymentorchestrator.model.flow;

import ai.msg.deploymentorchestrator.model.enums.ExecutionMode;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;


/**
 * A batch of nodes inside a stage. Groups always run one after another in declared order;
 * {@code mode} decides whether the nodes *within* a group fan out or run one by one.
 *
 * That is the whole "trigger multiple jobs in parallel or sequentially" knob: put three jobs
 * in one PARALLEL group to fan them out, or in three groups to chain them.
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
public class NodeGroup {

    private String id;

    private String name;

    /** As {@link FlowNode#isAutoNamed()}: the name was generated from the group's nodes. */
    private boolean autoNamed = false;

    private ExecutionMode mode = ExecutionMode.SEQUENTIAL;

    private List<FlowNode> nodes = new ArrayList<>();
}
