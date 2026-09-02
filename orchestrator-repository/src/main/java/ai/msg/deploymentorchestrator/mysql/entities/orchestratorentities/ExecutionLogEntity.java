package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.LogEntryDto;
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


/** One line of a run's log. Rows rather than a JSON blob so a long run can be paged and tailed. */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "execution_log", schema = "deployment_orchestrator")
public class ExecutionLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "execution_id", length = 64, nullable = false)
    private String executionId;

    @Column(name = "node_id", length = 191)
    private String nodeId;

    @Column(name = "level", length = 16, nullable = false)
    private String level;

    @Column(name = "message", columnDefinition = "text", nullable = false)
    private String message;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public LogEntryDto toDto() {
        return LogEntryDto.builder()
                .id(id)
                .level(level)
                .message(message)
                .nodeId(nodeId)
                .createdAt(createdAt)
                .build();
    }
}
