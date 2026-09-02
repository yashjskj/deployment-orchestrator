package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.NodeStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * The per-node record: what was actually sent, what came back, and how it ended. This is what
 * makes the query/curl response and the Jenkins build outcome visible in the UI, and what a
 * retry consults to decide which nodes to re-run.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NodeExecutionDto {

    private Long id;

    private String nodeId;

    private String nodeName;

    private NodeType nodeType;

    private StageType stage;

    private int groupIndex;

    private String groupName;

    private NodeStatus status;

    private int attempt;

    /** Resolved request: the build parameters, the curl command line, or the SQL as executed. */
    private String request;

    /** Captured response: Jenkins result + console tail, HTTP status + body, or the result rows. */
    private String response;

    private String errorMessage;

    /** Jenkins build url, or the jdbc target — whatever identifies the side effect externally. */
    private String externalRef;

    private Instant startedAt;

    private Instant finishedAt;

    private Long durationMs;
}
