package ai.msg.deploymentorchestrator.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;


/** The id_token the browser received from Google Identity Services. */
@Data
public class GoogleLoginRequest {

    @NotBlank
    private String idToken;
}
