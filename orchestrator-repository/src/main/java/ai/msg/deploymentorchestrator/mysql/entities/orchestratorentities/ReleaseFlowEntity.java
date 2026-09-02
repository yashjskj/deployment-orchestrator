package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.FlowDto;
import ai.msg.deploymentorchestrator.model.dto.FlowSummaryDto;
import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters.FlowDefinitionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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


/** A designed release flow. The whole designer document lives in the `definition` JSON column. */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "release_flow", schema = "deployment_orchestrator")
public class ReleaseFlowEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", length = 191, nullable = false, unique = true)
    private String name;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "environment", length = 64)
    private String environment;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private FlowStatus status;

    /** Bumped on every definition change; snapshotted onto each execution. */
    @Column(name = "version", nullable = false)
    private int version;

    @Convert(converter = FlowDefinitionConverter.class)
    @Column(name = "definition", columnDefinition = "json", nullable = false)
    private FlowDefinition definition;

    @Column(name = "created_by", length = 191)
    private String createdBy;

    @Column(name = "updated_by", length = 191)
    private String updatedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public FlowSummaryDto toSummary() {
        return FlowSummaryDto.builder()
                .id(id)
                .name(name)
                .description(description)
                .environment(environment)
                .status(status)
                .version(version)
                .nodeCount(definition == null ? 0 : definition.allNodes().size())
                .createdBy(createdBy)
                .updatedBy(updatedBy)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public FlowDto toDto() {
        FlowDto dto = new FlowDto();
        dto.setId(id);
        dto.setName(name);
        dto.setDescription(description);
        dto.setEnvironment(environment);
        dto.setStatus(status);
        dto.setVersion(version);
        dto.setNodeCount(definition == null ? 0 : definition.allNodes().size());
        dto.setCreatedBy(createdBy);
        dto.setUpdatedBy(updatedBy);
        dto.setCreatedAt(createdAt);
        dto.setUpdatedAt(updatedAt);
        dto.setDefinition(definition == null ? new FlowDefinition() : definition);
        return dto;
    }
}
