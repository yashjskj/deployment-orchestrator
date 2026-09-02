package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.model.enums.ExecutionType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** Row shape for the releases/history list. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecutionSummaryDto {

    private String id;

    private Long flowId;

    private String flowName;

    private int flowVersion;

    private String environment;

    private ExecutionType executionType;

    private ExecutionStatus status;

    private StageType currentStage;

    private String triggeredBy;

    private String approvedBy;

    private int attempt;

    /** Set on a ROLLBACK run: the DEPLOY run it undoes. */
    private String parentExecutionId;

    private int nodeTotal;

    private int nodeCompleted;

    private int nodeFailed;

    private Instant createdAt;

    private Instant startedAt;

    private Instant finishedAt;

    private Instant updatedAt;
}
