package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;


/** Create/update payload from the designer (SRE or release manager). */
@Data
public class SaveFlowRequest {

    @NotBlank
    @Size(max = 191)
    private String name;

    @Size(max = 1000)
    private String description;

    @Size(max = 64)
    private String environment;

    private FlowStatus status = FlowStatus.DRAFT;

    private FlowDefinition definition;
}
