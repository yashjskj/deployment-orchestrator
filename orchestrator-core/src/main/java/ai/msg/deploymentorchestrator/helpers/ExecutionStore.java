package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.exception.NotFoundException;
import ai.msg.deploymentorchestrator.helpers.executor.NodeOutcome;
import ai.msg.deploymentorchestrator.model.dto.ApprovalDto;
import ai.msg.deploymentorchestrator.model.dto.ExecutionDetailDto;
import ai.msg.deploymentorchestrator.model.dto.ExecutionSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.LogEntryDto;
import ai.msg.deploymentorchestrator.model.dto.NodeExecutionDto;
import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ExecutionApprovalEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ExecutionLogEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.FlowExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.NodeExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.ExecutionApprovalRepository;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.ExecutionLogRepository;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.FlowExecutionRepository;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.NodeExecutionRepository;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;


/**
 * Every read and write of execution state.
 *
 * The engine keeps nothing in memory that matters: each node transition is committed here before
 * the next one starts. That is what makes a run inspectable while it is in flight, resumable after
 * a crash, and rollback-able afterwards — and it is why the mutating methods here use
 * REQUIRES_NEW. The engine is not inside a transaction (it runs for minutes or hours across
 * Jenkins polls), so each update has to be its own short transaction rather than joining a
 * long-lived one that would hold a connection for the whole release.
 */
@RequiredArgsConstructor
@Service
public class ExecutionStore {

    private static final Logger log = LogManager.getLogger(ExecutionStore.class);

    private static final int MAX_LOG_LINES = 5000;

    /**
     * How long a RUNNING row may go without a heartbeat before it is considered abandoned.
     * Comfortably above the 60s heartbeat interval so a slow database or a GC pause cannot cause a
     * live release to be reaped.
     */
    private static final Duration STALE_RUN_THRESHOLD = Duration.ofMinutes(5);

    private final FlowExecutionRepository executionRepository;

    private final NodeExecutionRepository nodeExecutionRepository;

    private final ExecutionLogRepository logRepository;

    private final ExecutionApprovalRepository approvalRepository;

    private final ExecutionConfig executionConfig;

    // ---------------------------------------------------------------- reads

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public FlowExecutionEntity require(String executionId) {
        return executionRepository.findById(executionId)
                .orElseThrow(() -> new NotFoundException("No such execution: " + executionId));
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<ExecutionSummaryDto> list(Long flowId, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 500)));
        List<FlowExecutionEntity> found = flowId == null
                ? executionRepository.findAllByOrderByCreatedAtDesc(page)
                : executionRepository.findAllByFlowIdOrderByCreatedAtDesc(flowId, page);

        return found.stream().map(entity -> {
            ExecutionSummaryDto summary = entity.toSummary();
            applyNodeCounts(summary, nodeExecutionRepository.findAllByExecutionIdOrderByIdAsc(entity.getId()));
            return summary;
        }).toList();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public ExecutionDetailDto detail(String executionId) {
        FlowExecutionEntity entity = require(executionId);
        List<NodeExecutionEntity> nodes = nodeExecutionRepository.findAllByExecutionIdOrderByIdAsc(executionId);

        ExecutionDetailDto detail = new ExecutionDetailDto();
        ExecutionSummaryDto summary = entity.toSummary();
        applyNodeCounts(summary, nodes);
        copySummary(summary, detail);

        detail.setDefinition(entity.definitionOrEmpty());
        detail.setMetadata(entity.getMetadata());
        detail.setNodes(nodes.stream().map(NodeExecutionEntity::toDto).toList());
        detail.setLogs(logRepository
                .findAllByExecutionIdOrderByIdAsc(executionId, PageRequest.of(0, MAX_LOG_LINES))
                .stream().map(ExecutionLogEntity::toDto).toList());
        detail.setApprovals(approvalRepository.findAllByExecutionIdOrderByIdAsc(executionId)
                .stream().map(ExecutionApprovalEntity::toDto).toList());
        detail.setRollbackAvailable(hasRollbackableNodes(entity, nodes));
        return detail;
    }

    /** Incremental log tail so the UI can follow a long run without re-fetching what it has. */
    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<LogEntryDto> logsAfter(String executionId, Long afterId) {
        PageRequest page = PageRequest.of(0, MAX_LOG_LINES);
        List<ExecutionLogEntity> found = afterId == null
                ? logRepository.findAllByExecutionIdOrderByIdAsc(executionId, page)
                : logRepository.findAllByExecutionIdAndIdGreaterThanOrderByIdAsc(executionId, afterId, page);
        return found.stream().map(ExecutionLogEntity::toDto).toList();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<NodeExecutionEntity> nodes(String executionId) {
        return nodeExecutionRepository.findAllByExecutionIdOrderByIdAsc(executionId);
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<ApprovalDto> approvals(String executionId) {
        return approvalRepository.findAllByExecutionIdOrderByIdAsc(executionId)
                .stream().map(ExecutionApprovalEntity::toDto).toList();
    }

    // --------------------------------------------------------------- writes

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public FlowExecutionEntity save(FlowExecutionEntity entity) {
        entity.setUpdatedAt(Instant.now());
        return executionRepository.save(entity);
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public NodeExecutionEntity saveNode(NodeExecutionEntity entity) {
        entity.setUpdatedAt(Instant.now());
        return nodeExecutionRepository.save(entity);
    }

    /** Creates the PENDING node rows for a run, so the plan is visible before anything executes. */
    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void createPlannedNode(String executionId, FlowNode node, StageType stage, int groupIndex,
                                  String groupName) {
        Instant now = Instant.now();
        nodeExecutionRepository.save(NodeExecutionEntity.builder()
                .executionId(executionId)
                .nodeId(node.getId())
                .nodeName(node.getName())
                .nodeType(node.getType())
                .stage(stage)
                .groupIndex(groupIndex)
                .groupName(groupName)
                .status(node.isEnabled() ? NodeStatus.PENDING : NodeStatus.SKIPPED)
                .attempt(0)
                .updatedAt(now)
                .build());
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public Optional<NodeExecutionEntity> node(String executionId, String nodeId) {
        return nodeExecutionRepository.findByExecutionIdAndNodeId(executionId, nodeId);
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void markNodeRunning(String executionId, String nodeId, int attempt) {
        nodeExecutionRepository.findByExecutionIdAndNodeId(executionId, nodeId).ifPresent(node -> {
            Instant now = Instant.now();
            node.setStatus(NodeStatus.RUNNING);
            node.setAttempt(attempt);
            node.setStartedAt(now);
            node.setFinishedAt(null);
            node.setDurationMs(null);
            node.setErrorMessage(null);
            node.setUpdatedAt(now);
            nodeExecutionRepository.save(node);
        });
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void markNodeFinished(String executionId, String nodeId, NodeStatus status, NodeOutcome outcome) {
        nodeExecutionRepository.findByExecutionIdAndNodeId(executionId, nodeId).ifPresent(node -> {
            Instant now = Instant.now();
            node.setStatus(status);
            if (outcome != null) {
                node.setRequest(outcome.request());
                node.setResponse(outcome.response());
                node.setErrorMessage(outcome.error());
                node.setExternalRef(outcome.externalRef());
            }
            node.setFinishedAt(now);
            node.setDurationMs(node.getStartedAt() == null
                    ? null
                    : Duration.between(node.getStartedAt(), now).toMillis());
            node.setUpdatedAt(now);
            nodeExecutionRepository.save(node);
        });
    }

    /**
     * Replaces one node inside a run's definition snapshot, in place.
     *
     * This is the one thing allowed to amend a snapshot, and only for a node that has not
     * successfully run. Flow edits still never touch it — that separation is the whole reason the
     * snapshot exists — but a release stuck on a typo'd query has to be fixable without discarding
     * the four stages that already succeeded. Every amendment is logged and audited, and the failed
     * attempt's own request/response stay on the node row, so the history still shows what happened.
     *
     * @return the stage and group the node was found in, for the log message
     */
    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public Optional<NodeLocation> replaceNodeInSnapshot(String executionId, String nodeId, FlowNode replacement) {
        FlowExecutionEntity entity = executionRepository.findById(executionId).orElse(null);
        if (entity == null) return Optional.empty();

        FlowDefinition definition = entity.definitionOrEmpty();
        for (FlowStage stage : definition.orderedStages()) {
            List<NodeGroup> groups = stage.getGroups() == null ? List.of() : stage.getGroups();
            for (NodeGroup group : groups) {
                List<FlowNode> nodes = group.getNodes();
                if (nodes == null) continue;
                for (int i = 0; i < nodes.size(); i++) {
                    if (!nodeId.equals(nodes.get(i).getId())) continue;
                    // Mutating the list in place would fail on the immutable lists a rollback
                    // definition is built from, so rebuild it.
                    List<FlowNode> updated = new ArrayList<>(nodes);
                    updated.set(i, replacement);
                    group.setNodes(updated);
                    entity.setDefinitionSnapshot(definition);
                    entity.setUpdatedAt(Instant.now());
                    executionRepository.save(entity);
                    return Optional.of(new NodeLocation(stage.getStage(), group.getName()));
                }
            }
        }
        return Optional.empty();
    }

    /** Where a node sits in a definition — used for validation messages and log lines. */
    public record NodeLocation(StageType stage, String groupName) {
    }

    /** Keeps the node row's displayed name and type in step with an edited spec. */
    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void relabelNode(String executionId, String nodeId, String name, NodeType type) {
        nodeExecutionRepository.findByExecutionIdAndNodeId(executionId, nodeId).ifPresent(node -> {
            node.setNodeName(name);
            node.setNodeType(type);
            node.setUpdatedAt(Instant.now());
            nodeExecutionRepository.save(node);
        });
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void markNodeStatus(String executionId, String nodeId, NodeStatus status) {
        nodeExecutionRepository.findByExecutionIdAndNodeId(executionId, nodeId).ifPresent(node -> {
            node.setStatus(status);
            node.setUpdatedAt(Instant.now());
            nodeExecutionRepository.save(node);
        });
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void updateStatus(String executionId, ExecutionStatus status, StageType stage) {
        executionRepository.findById(executionId).ifPresent(entity -> {
            Instant now = Instant.now();
            entity.setStatus(status);
            if (stage != null) entity.setCurrentStage(stage);
            if (status == ExecutionStatus.RUNNING && entity.getStartedAt() == null) entity.setStartedAt(now);
            if (status.isTerminal()) entity.setFinishedAt(now);
            entity.setUpdatedAt(now);
            executionRepository.save(entity);
        });
    }

    /** @see FlowExecutionRepository#claimForExecution */
    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public boolean claim(String executionId) {
        return executionRepository.claimForExecution(executionId, Instant.now()) == 1;
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void log(String executionId, String level, String message, String nodeId) {
        try {
            logRepository.save(ExecutionLogEntity.builder()
                    .executionId(executionId)
                    .nodeId(nodeId)
                    .level(level)
                    .message(message)
                    .createdAt(Instant.now())
                    .build());
        }
        catch (Exception e) {
            // A log line that cannot be written must never abort the release it describes.
            log.warn("Could not append log line to execution {}: {}", executionId, e.getMessage());
        }
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void recordDecision(String executionId, String action, String actorEmail, String comment) {
        approvalRepository.save(ExecutionApprovalEntity.builder()
                .executionId(executionId)
                .action(action)
                .actorEmail(actorEmail)
                .comment(comment)
                .createdAt(Instant.now())
                .build());
    }

    // ------------------------------------------------------ housekeeping

    @Scheduled(fixedDelayString = "${orchestrator.execution.retention-sweep-interval-ms:3600000}",
               initialDelayString = "${orchestrator.execution.retention-sweep-interval-ms:3600000}")
    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void purgeExpired() {
        try {
            Instant cutoff = Instant.now().minus(Duration.ofDays(executionConfig.getHistoryRetentionDays()));
            int deleted = executionRepository.deleteFinishedBefore(cutoff);
            if (deleted > 0) {
                log.info("Retention sweep deleted {} finished execution(s) older than {}", deleted, cutoff);
            }
        }
        catch (Exception e) {
            log.warn("Retention sweep failed: {}", e.getMessage());
        }
    }

    /** Runs often enough that an abandoned release is noticed in minutes, not hours. */
    @Scheduled(fixedDelay = 60000, initialDelay = 90000)
    public void sweepStaleRuns() {
        try {
            reapStaleRuns();
        }
        catch (Exception e) {
            log.warn("Stale-run sweep failed: {}", e.getMessage());
        }
    }

    /** Keeps the runs this instance is driving from looking abandoned to the stale-run sweep. */
    @Transactional(transactionManager = "orchestratorTransactionManager", propagation = Propagation.REQUIRES_NEW)
    public void heartbeat(Collection<String> executionIds) {
        if (executionIds == null || executionIds.isEmpty()) return;
        try {
            executionRepository.touch(executionIds, Instant.now());
        }
        catch (Exception e) {
            log.warn("Heartbeat for {} running execution(s) failed: {}", executionIds.size(), e.getMessage());
        }
    }

    /**
     * Fails runs that claim to be RUNNING but stopped heartbeating — the instance that claimed
     * them is gone.
     *
     * They are marked FAILED rather than APPROVED-for-retry deliberately: an interrupted release
     * may have left a Jenkins build running or a statement half applied, and a release manager
     * should look before it resumes. FAILED is retryable, so resuming is one click once they have.
     */
    @Transactional(transactionManager = "orchestratorTransactionManager")
    public int reapStaleRuns() {
        Instant cutoff = Instant.now().minus(STALE_RUN_THRESHOLD);
        int reaped = 0;
        for (FlowExecutionEntity entity : executionRepository.findStaleRunning(cutoff)) {
            entity.setStatus(ExecutionStatus.FAILED);
            entity.setFinishedAt(Instant.now());
            entity.setUpdatedAt(Instant.now());
            executionRepository.save(entity);
            log(entity.getId(), "ERROR",
                    "Execution stopped heartbeating — the orchestrator instance running it went away. "
                            + "Retry to resume from the failed node.", null);
            for (NodeExecutionEntity node : nodeExecutionRepository.findAllByExecutionIdOrderByIdAsc(entity.getId())) {
                if (node.getStatus() == NodeStatus.RUNNING) {
                    node.setStatus(NodeStatus.FAILED);
                    node.setErrorMessage("Interrupted — the orchestrator instance running this node went away");
                    node.setFinishedAt(Instant.now());
                    node.setUpdatedAt(Instant.now());
                    nodeExecutionRepository.save(node);
                }
            }
            reaped++;
        }
        if (reaped > 0) log.warn("Reaped {} execution(s) that stopped heartbeating", reaped);
        return reaped;
    }

    // ----------------------------------------------------------- helpers

    private void applyNodeCounts(ExecutionSummaryDto summary, List<NodeExecutionEntity> nodes) {
        summary.setNodeTotal(nodes.size());
        summary.setNodeCompleted((int) nodes.stream()
                .filter(node -> node.getStatus() != null && node.getStatus().isTerminalSuccessful())
                .count());
        summary.setNodeFailed((int) nodes.stream()
                .filter(node -> node.getStatus() == NodeStatus.FAILED)
                .count());
    }

    private boolean hasRollbackableNodes(FlowExecutionEntity entity, List<NodeExecutionEntity> nodes) {
        List<FlowNode> definitionNodes = entity.definitionOrEmpty().allNodes();
        return nodes.stream()
                .filter(node -> node.getStatus() == NodeStatus.SUCCESS)
                .anyMatch(node -> definitionNodes.stream()
                        .anyMatch(candidate -> candidate.getId().equals(node.getNodeId())
                                && candidate.getRollback() != null));
    }

    private void copySummary(ExecutionSummaryDto from, ExecutionDetailDto to) {
        to.setId(from.getId());
        to.setFlowId(from.getFlowId());
        to.setFlowName(from.getFlowName());
        to.setFlowVersion(from.getFlowVersion());
        to.setEnvironment(from.getEnvironment());
        to.setExecutionType(from.getExecutionType());
        to.setStatus(from.getStatus());
        to.setCurrentStage(from.getCurrentStage());
        to.setTriggeredBy(from.getTriggeredBy());
        to.setApprovedBy(from.getApprovedBy());
        to.setAttempt(from.getAttempt());
        to.setParentExecutionId(from.getParentExecutionId());
        to.setNodeTotal(from.getNodeTotal());
        to.setNodeCompleted(from.getNodeCompleted());
        to.setNodeFailed(from.getNodeFailed());
        to.setCreatedAt(from.getCreatedAt());
        to.setStartedAt(from.getStartedAt());
        to.setFinishedAt(from.getFinishedAt());
        to.setUpdatedAt(from.getUpdatedAt());
    }

    /** Where a node's captured output is capped, exposed so executors and the engine agree. */
    public int maxResponseChars() {
        return executionConfig.getMaxResponseChars();
    }
}
