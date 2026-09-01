package ai.msg.deploymentorchestrator.model.enums;

/** Whether a run is rolling the release forward or undoing one. */
public enum ExecutionType {

    DEPLOY,

    /** Generated from a DEPLOY run: the rollback specs of its succeeded nodes, in reverse order. */
    ROLLBACK
}
