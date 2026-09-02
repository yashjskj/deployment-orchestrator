package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * A past revision of a flow definition. Every save snapshots the previous definition here, so a
 * bad edit can be restored without reconstructing the flow by hand.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlowVersionDto {

    private Long id;

    private int version;

    private String createdBy;

    private Instant createdAt;

    private FlowDefinition definition;
}
