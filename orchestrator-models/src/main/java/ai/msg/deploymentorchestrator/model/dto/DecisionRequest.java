package ai.msg.deploymentorchestrator.model.dto;

import lombok.Data;


/** Approve / reject / cancel / resume payload; the comment lands in the audit trail. */
@Data
public class DecisionRequest {

    private String comment;
}
