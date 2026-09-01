package ai.msg.deploymentorchestrator.model.enums;

/** How the nodes inside a single group relate to each other. */
public enum ExecutionMode {

    /** All nodes in the group start at once; the group finishes when the slowest one does. */
    PARALLEL,

    /** Nodes run one after another in declared order; a failure stops the rest of the group. */
    SEQUENTIAL
}
