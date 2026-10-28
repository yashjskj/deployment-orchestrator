package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * The caller's own Jenkins API token, as far as the UI needs to know: never the token itself.
 *
 * {@code valid} turns false when Jenkins last answered 401 for it, so the UI can ask for a new one
 * rather than letting every Jenkins call fail the same way.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JenkinsTokenStatusDto {

    /** The Jenkins username the token is used with — always the sign-in email. */
    private String username;

    private String jenkinsUrl;

    private boolean configured;

    private boolean valid;

    /** Why the token was last marked invalid, when it was. */
    private String lastError;

    private Instant verifiedAt;

    private Instant updatedAt;
}
