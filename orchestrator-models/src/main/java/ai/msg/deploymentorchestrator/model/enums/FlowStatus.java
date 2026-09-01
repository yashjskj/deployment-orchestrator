package ai.msg.deploymentorchestrator.model.enums;

/** Publication state of a release flow. Only ACTIVE flows can be triggered. */
public enum FlowStatus {

    DRAFT,
    ACTIVE,
    ARCHIVED
}
