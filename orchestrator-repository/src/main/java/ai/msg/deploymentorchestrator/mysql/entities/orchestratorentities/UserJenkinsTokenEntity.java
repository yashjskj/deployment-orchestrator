package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * One user's Jenkins API token, encrypted. Keyed by the sign-in email because that is both the
 * Jenkins username and what an execution records as the user it runs as.
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "user_jenkins_token", schema = "deployment_orchestrator")
public class UserJenkinsTokenEntity {

    @Id
    @Column(name = "email", length = 191, nullable = false)
    private String email;

    @Column(name = "token_ciphertext", length = 1024, nullable = false)
    private String tokenCiphertext;

    @Column(name = "valid", nullable = false)
    private boolean valid;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
