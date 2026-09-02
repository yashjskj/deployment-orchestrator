package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import jakarta.validation.constraints.NotNull;
import lombok.Data;


/**
 * Repairs one node of an in-flight release: the corrected spec, plus why.
 *
 * The node's id is taken from the path, not from this payload — node_execution rows are keyed on
 * (execution_id, node_id) and a retry finds the node by that id, so letting an edit change it would
 * orphan the node's own history.
 */
@Data
public class NodeEditRequest {

    @NotNull
    private FlowNode node;

    private String comment;

    /** Reset the node to PENDING and start the release again in one step. */
    private boolean retryNow = false;
}
