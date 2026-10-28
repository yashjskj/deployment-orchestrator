package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.ExecutionSummaryDto;
import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.model.enums.ExecutionType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters.FlowDefinitionConverter;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters.StringMapConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;


/**
 * One run of a release flow.
 *
 * {@code definitionSnapshot} is the definition as it stood when the run was created. Editing the
 * flow afterwards changes what the *next* run does and never what this one did — which is the
 * property that makes the stored state trustworthy for tracking and for building a rollback.
 *
 * A release manager may amend the snapshot for a single node that has *not* run successfully, to
 * fix a failed release forward (see ExecutionHelper#editNode). That is the only write to it after
 * creation, it is logged and audited, and the failed attempt's own request/response stay on the
 * node row — so the history still shows what was actually attempted.
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "flow_execution", schema = "deployment_orchestrator")
public class FlowExecutionEntity {

    /** Application-assigned (uuid-based) rather than auto-increment, so the UI can address a run immediately. */
    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    /** Null once the flow it came from is deleted; flowName keeps the run readable regardless. */
    @Column(name = "flow_id")
    private Long flowId;

    @Column(name = "flow_name", length = 191, nullable = false)
    private String flowName;

    @Column(name = "flow_version", nullable = false)
    private int flowVersion;

    @Column(name = "environment", length = 64)
    private String environment;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_type", length = 32, nullable = false)
    private ExecutionType executionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private ExecutionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_stage", length = 32)
    private StageType currentStage;

    @Convert(converter = FlowDefinitionConverter.class)
    @Column(name = "definition_snapshot", columnDefinition = "json", nullable = false)
    private FlowDefinition definitionSnapshot;

    @Convert(converter = StringMapConverter.class)
    @Column(name = "metadata", columnDefinition = "json")
    private Map<String, String> metadata;

    @Column(name = "triggered_by", length = 191)
    private String triggeredBy;

    @Column(name = "approved_by", length = 191)
    private String approvedBy;

    /**
     * Whose Jenkins token this run's Jenkins nodes use — whoever last started it. Null on rows
     * from before per-user tokens; {@link #jenkinsUser()} falls back for those.
     */
    @Column(name = "run_as", length = 191)
    private String runAs;

    @Column(name = "attempt", nullable = false)
    private int attempt;

    @Column(name = "parent_execution_id", length = 64)
    private String parentExecutionId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** The user a Jenkins node runs as: run_as, else the approver, else whoever triggered it. */
    public String jenkinsUser() {
        if (runAs != null && !runAs.isBlank()) return runAs;
        if (approvedBy != null && !approvedBy.isBlank()) return approvedBy;
        return triggeredBy;
    }

    public ExecutionSummaryDto toSummary() {
        return ExecutionSummaryDto.builder()
                .id(id)
                .flowId(flowId)
                .flowName(flowName)
                .flowVersion(flowVersion)
                .environment(environment)
                .executionType(executionType)
                .status(status)
                .currentStage(currentStage)
                .triggeredBy(triggeredBy)
                .approvedBy(approvedBy)
                .attempt(attempt)
                .parentExecutionId(parentExecutionId)
                .createdAt(createdAt)
                .startedAt(startedAt)
                .finishedAt(finishedAt)
                .updatedAt(updatedAt)
                .build();
    }

    public FlowDefinition definitionOrEmpty() {
        return definitionSnapshot == null ? new FlowDefinition() : definitionSnapshot;
    }
}
