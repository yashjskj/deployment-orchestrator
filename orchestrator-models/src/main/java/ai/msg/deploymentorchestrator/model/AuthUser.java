package ai.msg.deploymentorchestrator.model;

import ai.msg.deploymentorchestrator.model.enums.UserRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * The authenticated caller, reconstructed from the session JWT on every request. Held as the
 * Spring Security principal, so controllers can take it straight off the authentication.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthUser {

    private Long id;

    private String email;

    private String name;

    private UserRole role;

    public boolean canEditFlows() {
        return role != null && role.canEditFlows();
    }

    public boolean canApproveAndTrigger() {
        return role != null && role.canApproveAndTrigger();
    }
}
