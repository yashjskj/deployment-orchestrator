package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;


/** Create-or-update payload for the allowed-user list (release managers only). */
@Data
public class SaveUserRequest {

    @NotBlank
    @Email
    private String email;

    private String name;

    @NotNull
    private UserRole role;

    private boolean enabled = true;
}
