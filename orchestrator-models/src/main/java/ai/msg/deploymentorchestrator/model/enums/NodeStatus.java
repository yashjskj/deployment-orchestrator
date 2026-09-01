package ai.msg.deploymentorchestrator.model.enums;

/** Per-node outcome inside one execution. */
public enum NodeStatus {

    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,

    /** Deliberately not run: an upstream node failed, or the node was disabled. */
    SKIPPED,

    /** Failed, but the node is marked continue-on-failure so the flow moved on. */
    FAILED_IGNORED,

    /** A MANUAL_GATE node waiting on a release manager. */
    WAITING_APPROVAL;

    public boolean isTerminalSuccessful() {
        return this == SUCCESS || this == SKIPPED || this == FAILED_IGNORED;
    }
}
