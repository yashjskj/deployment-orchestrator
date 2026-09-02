package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.NodeExecutionDto;
import ai.msg.deploymentorchestrator.model.enums.NodeStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * One node's outcome inside one run — the unit a retry restarts from and the row that carries the
 * captured query rows / curl body / Jenkins console tail the UI displays.
 *
 * Unique on (execution_id, node_id): a retry updates the existing row rather than appending a
 * second one, so the execution view always shows one line per node with its latest attempt.
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "node_execution", schema = "deployment_orchestrator")
public class NodeExecutionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "execution_id", length = 64, nullable = false)
    private String executionId;

    @Column(name = "node_id", length = 191, nullable = false)
    private String nodeId;

    @Column(name = "node_name", length = 191)
    private String nodeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "node_type", length = 32, nullable = false)
    private NodeType nodeType;

    @Enumerated(EnumType.STRING)
    @Column(name = "stage", length = 32, nullable = false)
    private StageType stage;

    @Column(name = "group_index", nullable = false)
    private int groupIndex;

    @Column(name = "group_name", length = 191)
    private String groupName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private NodeStatus status;

    @Column(name = "attempt", nullable = false)
    private int attempt;

    @Column(name = "request", columnDefinition = "mediumtext")
    private String request;

    @Column(name = "response", columnDefinition = "mediumtext")
    private String response;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "external_ref", length = 512)
    private String externalRef;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public NodeExecutionDto toDto() {
        return NodeExecutionDto.builder()
                .id(id)
                .nodeId(nodeId)
                .nodeName(nodeName)
                .nodeType(nodeType)
                .stage(stage)
                .groupIndex(groupIndex)
                .groupName(groupName)
                .status(status)
                .attempt(attempt)
                .request(request)
                .response(response)
                .errorMessage(errorMessage)
                .externalRef(externalRef)
                .startedAt(startedAt)
                .finishedAt(finishedAt)
                .durationMs(durationMs)
                .build();
    }
}
