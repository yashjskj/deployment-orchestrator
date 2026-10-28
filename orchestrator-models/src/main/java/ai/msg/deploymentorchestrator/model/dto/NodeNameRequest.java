package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;


/** A node the designer wants a name for, with where it sits for context. */
@Data
public class NodeNameRequest {

    private StageType stage;

    private String groupName;

    /** Flow-level context, so names fit the flow they are in rather than being written in isolation. */
    private String flowName;

    private String environment;

    /** Placeholder keys the run supplies (e.g. NPM_BUILD) — they often hint at what a service is called. */
    private List<String> metadataKeys;

    /** Names of the flow's other nodes, so this one matches their style and abbreviations. */
    private List<String> otherNames;

    @NotNull
    private FlowNode node;
}
