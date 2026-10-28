package ai.msg.deploymentorchestrator.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;


/**
 * The new identity for a cloned flow. The definition is copied server-side from the source flow,
 * so it is not part of the payload; the designer is where the copy then gets edited.
 */
@Data
public class CloneFlowRequest {

    @NotBlank
    @Size(max = 191)
    private String name;

    @Size(max = 1000)
    private String description;

    @Size(max = 64)
    private String environment;
}
