package ai.msg.deploymentorchestrator.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;


/** A user setting or replacing their own Jenkins API token. */
@Data
public class SaveJenkinsTokenRequest {

    @NotBlank
    @Size(max = 256)
    private String token;
}
