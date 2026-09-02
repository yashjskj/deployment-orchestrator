package ai.msg.deploymentorchestrator.model.enums;

import java.util.Set;


/** Lifecycle of one run of a release flow. */
public enum ExecutionStatus {

    /** Created by a release manager, waiting for an approval decision. */
    PENDING_APPROVAL,

    /** Approved and claimable by an execution engine, but not started yet. */
    APPROVED,

    /** Claimed by an engine and currently executing. */
    RUNNING,

    /** A MANUAL_GATE node is holding the flow; a release manager has to resume it. */
    PAUSED,

    /** Every node reached a terminal non-failed state. */
    SUCCESS,

    /** At least one node failed and was not marked continue-on-failure. Retryable. */
    FAILED,

    /** An approver rejected it; it never ran. */
    REJECTED,

    /** Cancelled by a release manager. */
    CANCELLED;

    private static final Set<ExecutionStatus> TERMINAL =
            Set.of(SUCCESS, FAILED, REJECTED, CANCELLED);

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }

    /** Only a failed or paused run can be resumed from its failed node. */
    public boolean isRetryable() {
        return this == FAILED || this == PAUSED;
    }
}
