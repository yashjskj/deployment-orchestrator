package ai.msg.deploymentorchestrator.model.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;


/** Release manager asking for a run of a flow. */
@Data
public class TriggerRequest {

    private String comment;

    /** Merged over the definition's metadata for this run only (ticket id, release tag, ...). */
    private Map<String, String> metadata = new LinkedHashMap<>();

    /**
     * Skip the approval step for this run. Only honoured for a release manager — who is the
     * approver anyway — and recorded as a self-approval in the audit trail.
     */
    private boolean autoApprove = false;
}
