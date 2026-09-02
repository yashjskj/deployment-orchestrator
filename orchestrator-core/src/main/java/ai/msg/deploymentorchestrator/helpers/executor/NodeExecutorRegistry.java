package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.model.enums.NodeType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;


/**
 * Dispatch table from node type to executor, built from whatever {@link NodeExecutor} beans exist.
 * Adding a node type means adding an enum constant and a bean — nothing here changes.
 */
@Component
public class NodeExecutorRegistry {

    private static final Logger log = LogManager.getLogger(NodeExecutorRegistry.class);

    private final Map<NodeType, NodeExecutor> executors = new EnumMap<>(NodeType.class);

    public NodeExecutorRegistry(List<NodeExecutor> discovered) {
        for (NodeExecutor executor : discovered) {
            NodeExecutor previous = executors.put(executor.supportedType(), executor);
            if (previous != null) {
                throw new IllegalStateException("Two executors claim node type " + executor.supportedType()
                        + ": " + previous.getClass().getName() + " and " + executor.getClass().getName());
            }
        }
        log.info("Node executors registered: {}", executors.keySet());
    }

    public NodeExecutor forType(NodeType type) {
        NodeExecutor executor = executors.get(type);
        if (executor == null) throw new IllegalStateException("No executor registered for node type " + type);
        return executor;
    }
}
