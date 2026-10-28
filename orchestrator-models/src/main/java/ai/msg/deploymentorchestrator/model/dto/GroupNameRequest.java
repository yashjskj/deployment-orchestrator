package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;


/** A group the designer wants a name for: its nodes, in order. */
@Data
public class GroupNameRequest {

    private StageType stage;

    private boolean parallel;

    /** Flow-level context, so names fit the flow they are in rather than being written in isolation. */
    private String flowName;

    private String environment;

    /** Names of the flow's other groups, so this one matches their style. */
    private List<String> otherNames;

    @NotEmpty
    private List<FlowNode> nodes;
}
