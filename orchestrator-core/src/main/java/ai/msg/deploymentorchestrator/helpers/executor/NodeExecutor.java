package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;


/**
 * Runs one kind of node. Implementations must not throw for an ordinary failure — a failed
 * Jenkins build, a SQL error or a 500 from a curl step are all {@link NodeOutcome#failed} results
 * carrying the detail, because the engine records them and moves on rather than unwinding.
 */
public interface NodeExecutor {

    NodeType supportedType();

    NodeOutcome execute(FlowNode node, NodeExecutionContext context);
}
