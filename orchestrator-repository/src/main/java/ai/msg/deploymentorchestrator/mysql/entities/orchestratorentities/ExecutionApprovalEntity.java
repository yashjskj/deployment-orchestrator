package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.ApprovalDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** Who decided what about a run, and when. */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "execution_approval", schema = "deployment_orchestrator")
public class ExecutionApprovalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "execution_id", length = 64, nullable = false)
    private String executionId;

    /** APPROVE | REJECT | CANCEL | RESUME | RETRY | ROLLBACK */
    @Column(name = "action", length = 32, nullable = false)
    private String action;

    @Column(name = "actor_email", length = 191, nullable = false)
    private String actorEmail;

    @Column(name = "comment", length = 1000)
    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public ApprovalDto toDto() {
        return ApprovalDto.builder()
                .id(id)
                .action(action)
                .actorEmail(actorEmail)
                .comment(comment)
                .createdAt(createdAt)
                .build();
    }
}
