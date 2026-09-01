package ai.msg.deploymentorchestrator.model.enums;

/**
 * Access levels, ordered least to most privileged.
 *
 * <ul>
 *   <li>{@link #READ_ONLY} — can view flows, executions, logs and responses.</li>
 *   <li>{@link #SRE} — everything READ_ONLY can do, plus create/edit/delete release flows.</li>
 *   <li>{@link #RELEASE_MANAGER} — everything SRE can do, plus approve, trigger, retry,
 *       roll back a release and manage the allowed-user list.</li>
 * </ul>
 */
public enum UserRole {

    READ_ONLY,
    SRE,
    RELEASE_MANAGER;

    public boolean canEditFlows() {
        return this == SRE || this == RELEASE_MANAGER;
    }

    public boolean canApproveAndTrigger() {
        return this == RELEASE_MANAGER;
    }
}
