package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.FlowVersionDto;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters.FlowDefinitionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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


/** A superseded revision of a flow definition, kept so an edit can be undone. */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "release_flow_version", schema = "deployment_orchestrator")
public class ReleaseFlowVersionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "flow_id", nullable = false)
    private Long flowId;

    @Column(name = "version", nullable = false)
    private int version;

    @Convert(converter = FlowDefinitionConverter.class)
    @Column(name = "definition", columnDefinition = "json", nullable = false)
    private FlowDefinition definition;

    @Column(name = "created_by", length = 191)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public FlowVersionDto toDto() {
        return FlowVersionDto.builder()
                .id(id)
                .version(version)
                .createdBy(createdBy)
                .createdAt(createdAt)
                .definition(definition)
                .build();
    }
}
