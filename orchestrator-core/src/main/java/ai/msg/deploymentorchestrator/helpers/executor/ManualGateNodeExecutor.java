package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import org.springframework.stereotype.Component;


/**
 * A MANUAL_GATE never actually "executes" — the engine recognises the type before dispatch and
 * parks the run as PAUSED until a release manager resumes it. This exists so the registry has an
 * entry for every node type and a definition that reaches here (which would be a bug) fails
 * loudly rather than being silently treated as passed.
 */
@Component
public class ManualGateNodeExecutor implements NodeExecutor {

    @Override
    public NodeType supportedType() {
        return NodeType.MANUAL_GATE;
    }

    @Override
    public NodeOutcome execute(FlowNode node, NodeExecutionContext context) {
        return NodeOutcome.failed(null, null,
                "Manual gate '" + node.getName() + "' reached the executor; it should have paused the run", null);
    }
}
