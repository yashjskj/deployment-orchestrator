package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** An approval decision recorded against an execution. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApprovalDto {

    private Long id;

    /** APPROVE | REJECT | CANCEL | RESUME | RETRY | ROLLBACK */
    private String action;

    private String actorEmail;

    private String comment;

    private Instant createdAt;
}
