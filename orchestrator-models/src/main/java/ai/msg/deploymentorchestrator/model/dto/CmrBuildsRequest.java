package ai.msg.deploymentorchestrator.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class CmrBuildsRequest {
    @NotBlank
    private String cmrNumber;
}
