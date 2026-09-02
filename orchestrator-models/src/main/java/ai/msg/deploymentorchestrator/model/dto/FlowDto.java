package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;


/** A flow with its full definition, as loaded by the designer. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
// No @Builder: Lombok's generated builder() would hide FlowSummaryDto's with an
// incompatible return type. These are populated with setters.
public class FlowDto extends FlowSummaryDto {

    private FlowDefinition definition;
}
