package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** Row shape for the flow list — everything except the (potentially large) definition. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlowSummaryDto {

    private Long id;

    private String name;

    private String description;

    private String environment;

    private FlowStatus status;

    private int version;

    private int nodeCount;

    private String createdBy;

    private String updatedBy;

    private Instant createdAt;

    private Instant updatedAt;
}
