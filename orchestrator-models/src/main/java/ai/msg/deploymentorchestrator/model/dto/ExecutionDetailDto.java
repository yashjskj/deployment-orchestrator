package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;


/**
 * Everything the execution view polls for: the run's summary, the definition snapshot it is
 * running (never the flow's current definition — editing a flow must not rewrite history), the
 * per-node records, the log, and the approval trail.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
// No @Builder: Lombok's generated builder() would hide ExecutionSummaryDto's with an
// incompatible return type. These are populated with setters.
public class ExecutionDetailDto extends ExecutionSummaryDto {

    private FlowDefinition definition;

    private Map<String, String> metadata;

    private List<NodeExecutionDto> nodes;

    private List<LogEntryDto> logs;

    private List<ApprovalDto> approvals;

    /** True when this run has at least one succeeded node that declares a rollback action. */
    private boolean rollbackAvailable;
}
