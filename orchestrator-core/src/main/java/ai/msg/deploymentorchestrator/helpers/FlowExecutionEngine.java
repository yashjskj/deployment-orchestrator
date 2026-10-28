package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.helpers.executor.NodeExecutionContext;
import ai.msg.deploymentorchestrator.helpers.executor.NodeExecutorRegistry;
import ai.msg.deploymentorchestrator.helpers.executor.NodeOutcome;
import ai.msg.deploymentorchestrator.model.enums.ExecutionMode;
import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.FlowExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.NodeExecutionEntity;
import ai.msg.deploymentorchestrator.util.JsonEvent;
import ai.msg.deploymentorchestrator.util.LoggerEnums.JSON_LOGGER_FIELDS;
import ai.msg.deploymentorchestrator.util.LoggerEnums.MODULE_NAME;
import jakarta.annotation.PreDestroy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/**
 * Drives one run: stages in order, groups in order, nodes inside a group either fanned out or
 * chained.
 *
 * Two design points are worth stating because they are what the feature list actually rests on.
 *
 * <b>Resume is per node, not per stage.</b> A node whose stored status is already terminal-
 * successful is skipped; everything else is executed. So a retry of a run where two of three
 * parallel jobs passed re-triggers only the third, and a node added to the flow after a failure
 * still gets its turn. Deciding at stage granularity is the tempting shortcut and it is wrong in
 * both directions — it re-runs work that succeeded and it silently skips work that was added.
 *
 * <b>State is committed before moving on.</b> Nothing about progress lives only in this object,
 * so the UI sees a run as it happens and a crash leaves a truthful record to resume from.
 */
@Service
public class FlowExecutionEngine {

    private static final Logger log = LogManager.getLogger(FlowExecutionEngine.class);

    private final ExecutionStore store;

    private final NodeExecutorRegistry executors;

    private final ExecutionConfig executionConfig;

    /** One thread per concurrently-driven run. */
    private final ExecutorService flowPool;

    /** Shared pool for the nodes of a PARALLEL group. */
    private final ExecutorService nodePool;

    /**
     * Runs a release manager asked to stop. Checked between nodes rather than mid-node: a Jenkins
     * build already triggered cannot be un-triggered, and pretending otherwise would be worse than
     * letting the in-flight node finish and stopping cleanly after it.
     */
    private final Set<String> cancelRequested = ConcurrentHashMap.newKeySet();

    /**
     * Runs this instance is currently driving. Heartbeated so the stale-run sweep can tell a
     * release that is waiting on a 40-minute Jenkins build from one whose instance has died.
     */
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public FlowExecutionEngine(ExecutionStore store, NodeExecutorRegistry executors,
                              ExecutionConfig executionConfig) {
        this.store = store;
        this.executors = executors;
        this.executionConfig = executionConfig;
        this.flowPool = Executors.newFixedThreadPool(Math.max(1, executionConfig.getFlowPoolSize()),
                namedThreadFactory("orchestrator-flow-"));
        this.nodePool = Executors.newFixedThreadPool(Math.max(1, executionConfig.getNodePoolSize()),
                namedThreadFactory("orchestrator-node-"));
    }

    @PreDestroy
    void shutdown() {
        flowPool.shutdownNow();
        nodePool.shutdownNow();
    }

    /**
     * Claims the run and, if the claim is won, drives it on a background thread.
     *
     * @return true when this instance took the run
     */
    public boolean claimAndStart(String executionId) {
        if (!store.claim(executionId)) {
            log.debug("Execution {} was already claimed elsewhere", executionId);
            return false;
        }
        active.add(executionId);
        flowPool.submit(() -> {
            try {
                drive(executionId);
            }
            catch (Exception e) {
                JsonEvent.of(MODULE_NAME.flow_engine, "execution_crashed")
                        .field(JSON_LOGGER_FIELDS.executionId, executionId)
                        .field(JSON_LOGGER_FIELDS.executionStatus, ExecutionStatus.FAILED)
                        .field(JSON_LOGGER_FIELDS.error, e.getMessage())
                        .exception(e)
                        .error("Execution crashed with an internal orchestrator error");
                store.log(executionId, "ERROR", "Internal orchestrator error: " + e.getMessage(), null);
                store.updateStatus(executionId, ExecutionStatus.FAILED, null);
            }
            finally {
                active.remove(executionId);
                cancelRequested.remove(executionId);
            }
        });
        return true;
    }

    /** @see #active */
    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void heartbeatActiveRuns() {
        store.heartbeat(active);
    }

    public void requestCancel(String executionId) {
        cancelRequested.add(executionId);
    }

    // ------------------------------------------------------------------ run

    private void drive(String executionId) {
        FlowExecutionEntity entity = store.require(executionId);
        FlowDefinition definition = entity.definitionOrEmpty();
        Map<String, String> metadata = entity.getMetadata() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(entity.getMetadata());
        NodeExecutionContext context = new NodeExecutionContext(executionId, metadata, entity.jenkinsUser());

        Map<JSON_LOGGER_FIELDS, Object> runFields = new LinkedHashMap<>();
        runFields.put(JSON_LOGGER_FIELDS.executionId, executionId);
        runFields.put(JSON_LOGGER_FIELDS.flowName, entity.getFlowName());
        runFields.put(JSON_LOGGER_FIELDS.flowVersion, entity.getFlowVersion());
        runFields.put(JSON_LOGGER_FIELDS.runAttempt, entity.getAttempt());
        Instant runStart = Instant.now();
        JsonEvent.of(MODULE_NAME.flow_engine, "execution_started").fields(runFields)
                .info(entity.getAttempt() > 1 ? "Resuming execution" : "Starting execution");

        store.log(executionId, "INFO", entity.getAttempt() > 1
                ? "▶ Resuming " + entity.getFlowName() + " (attempt " + entity.getAttempt() + ")"
                : "▶ Starting " + entity.getFlowName() + " v" + entity.getFlowVersion(), null);

        for (FlowStage stage : definition.orderedStages()) {
            if (stage.getGroups() == null || stage.getGroups().isEmpty()) continue;

            store.updateStatus(executionId, ExecutionStatus.RUNNING, stage.getStage());
            store.log(executionId, "INFO", "── " + label(stage.getStage()) + " ──", null);

            Map<JSON_LOGGER_FIELDS, Object> stageFields = new LinkedHashMap<>(runFields);
            stageFields.put(JSON_LOGGER_FIELDS.stage, stage.getStage());
            Instant stageStart = Instant.now();
            JsonEvent.of(MODULE_NAME.flow_engine, "stage_started").fields(stageFields).info("Stage started");

            StageOutcome outcome = runStage(executionId, stage, context, stageFields);
            JsonEvent stageEvent = JsonEvent.of(MODULE_NAME.flow_engine, "stage_finished").fields(stageFields)
                    .field(JSON_LOGGER_FIELDS.executionStatus, outcome)
                    .field(JSON_LOGGER_FIELDS.durationMs, millisSince(stageStart));
            if (outcome == StageOutcome.FAILED) stageEvent.error("Stage failed");
            else if (outcome == StageOutcome.COMPLETED) stageEvent.info("Stage completed");
            else stageEvent.warn("Stage stopped: " + outcome);

            if (outcome != StageOutcome.COMPLETED) {
                ExecutionStatus runStatus = switch (outcome) {
                    case PAUSED -> ExecutionStatus.PAUSED;
                    case CANCELLED -> ExecutionStatus.CANCELLED;
                    default -> ExecutionStatus.FAILED;
                };
                logRunFinished(stageFields, runStatus, runStart);
            }
            if (outcome == StageOutcome.PAUSED) {
                // A manual gate is holding the release; the run stays PAUSED and a resume
                // re-enters here and skips everything already done.
                return;
            }
            if (outcome == StageOutcome.CANCELLED) {
                store.log(executionId, "WARN", "■ Cancelled after " + label(stage.getStage()), null);
                store.updateStatus(executionId, ExecutionStatus.CANCELLED, stage.getStage());
                return;
            }
            if (outcome == StageOutcome.FAILED) {
                store.log(executionId, "ERROR",
                        "✗ " + label(stage.getStage()) + " failed — the release is halted. "
                                + "Fix the cause and retry to resume from the failed node.", null);
                store.updateStatus(executionId, ExecutionStatus.FAILED, stage.getStage());
                return;
            }
            store.log(executionId, "SUCCESS", "✓ " + label(stage.getStage()) + " complete", null);
        }

        store.log(executionId, "SUCCESS", "✓ " + entity.getFlowName() + " finished successfully", null);
        store.updateStatus(executionId, ExecutionStatus.SUCCESS, StageType.POST_DEPLOYMENT);
        logRunFinished(runFields, ExecutionStatus.SUCCESS, runStart);
    }

    private void logRunFinished(Map<JSON_LOGGER_FIELDS, Object> where, ExecutionStatus status, Instant runStart) {
        JsonEvent event = JsonEvent.of(MODULE_NAME.flow_engine, "execution_finished").fields(where)
                .field(JSON_LOGGER_FIELDS.executionStatus, status)
                .field(JSON_LOGGER_FIELDS.durationMs, millisSince(runStart));
        switch (status) {
            case SUCCESS -> event.info("Execution finished successfully");
            case FAILED -> event.error("Execution failed");
            default -> event.warn("Execution stopped: " + status);
        }
    }

    private enum StageOutcome {
        COMPLETED,
        FAILED,
        PAUSED,
        CANCELLED
    }

    private StageOutcome runStage(String executionId, FlowStage stage, NodeExecutionContext context,
                                  Map<JSON_LOGGER_FIELDS, Object> stageFields) {
        List<NodeGroup> groups = stage.getGroups();
        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            NodeGroup group = groups.get(groupIndex);
            if (cancelRequested.contains(executionId)) return StageOutcome.CANCELLED;

            Map<JSON_LOGGER_FIELDS, Object> groupFields = new LinkedHashMap<>(stageFields);
            groupFields.put(JSON_LOGGER_FIELDS.groupName, group.getName());
            groupFields.put(JSON_LOGGER_FIELDS.groupMode, group.getMode());

            List<FlowNode> todo = new ArrayList<>();
            for (FlowNode node : group.getNodes() == null ? List.<FlowNode>of() : group.getNodes()) {
                Optional<NodeExecutionEntity> stored = store.node(executionId, node.getId());

                if (!node.isEnabled()) {
                    store.markNodeStatus(executionId, node.getId(), NodeStatus.SKIPPED);
                    nodeEvent("node_skipped", groupFields, node).field(JSON_LOGGER_FIELDS.nodeStatus, NodeStatus.SKIPPED)
                            .info("Node skipped — disabled in the flow");
                    continue;
                }
                if (stored.map(row -> row.getStatus() != null && row.getStatus().isTerminalSuccessful())
                        .orElse(false)) {
                    store.log(executionId, "INFO",
                            "⏭ " + node.getName() + " already succeeded — not re-run", node.getId());
                    nodeEvent("node_skipped", groupFields, node)
                            .field(JSON_LOGGER_FIELDS.nodeStatus, stored.get().getStatus())
                            .info("Node skipped — already succeeded in an earlier attempt");
                    continue;
                }
                todo.add(node);
            }
            if (todo.isEmpty()) continue;

            // A manual gate parks the whole run. It is handled before dispatch so that a gate
            // sharing a PARALLEL group with real work does not have that work started first.
            for (FlowNode node : todo) {
                if (node.getType() == NodeType.MANUAL_GATE) {
                    store.markNodeStatus(executionId, node.getId(), NodeStatus.WAITING_APPROVAL);
                    nodeEvent("node_waiting_approval", groupFields, node)
                            .field(JSON_LOGGER_FIELDS.nodeStatus, NodeStatus.WAITING_APPROVAL)
                            .warn("Manual gate reached — waiting for a release manager to resume");
                    store.log(executionId, "WARN",
                            "⏸ Waiting at manual gate '" + node.getName() + "' — a release manager must resume",
                            node.getId());
                    store.updateStatus(executionId, ExecutionStatus.PAUSED, stage.getStage());
                    return StageOutcome.PAUSED;
                }
            }

            store.log(executionId, "INFO",
                    "▸ " + group.getName() + " — " + todo.size() + " node(s), "
                            + (group.getMode() == ExecutionMode.PARALLEL ? "in parallel" : "one after another"), null);

            boolean groupOk = group.getMode() == ExecutionMode.PARALLEL
                    ? runParallel(executionId, todo, context, groupFields)
                    : runSequential(executionId, todo, context, groupFields);

            if (!groupOk) return StageOutcome.FAILED;
            if (cancelRequested.contains(executionId)) return StageOutcome.CANCELLED;
        }
        return StageOutcome.COMPLETED;
    }

    private boolean runSequential(String executionId, List<FlowNode> nodes, NodeExecutionContext context,
                                  Map<JSON_LOGGER_FIELDS, Object> groupFields) {
        for (FlowNode node : nodes) {
            if (cancelRequested.contains(executionId)) return true;
            if (!runNodeWithRetries(executionId, node, context, groupFields) && !node.isContinueOnFailure()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Fans the group out and waits for all of it.
     *
     * Every node is awaited even once one has failed: they were started together, and abandoning
     * the others would leave Jenkins builds running with no record of how they ended. The group
     * fails if any node failed and was not marked continue-on-failure.
     */
    private boolean runParallel(String executionId, List<FlowNode> nodes, NodeExecutionContext context,
                                Map<JSON_LOGGER_FIELDS, Object> groupFields) {
        List<CompletableFuture<Boolean>> futures = nodes.stream()
                .map(node -> CompletableFuture.supplyAsync(
                        () -> runNodeWithRetries(executionId, node, context, groupFields)
                                || node.isContinueOnFailure(),
                        nodePool))
                .toList();

        boolean allOk = true;
        for (CompletableFuture<Boolean> future : futures) {
            try {
                allOk &= future.join();
            }
            catch (Exception e) {
                JsonEvent.of(MODULE_NAME.flow_engine, "parallel_node_crashed").fields(groupFields)
                        .field(JSON_LOGGER_FIELDS.error, e.getMessage())
                        .exception(e)
                        .error("A parallel node threw outside its executor");
                allOk = false;
            }
        }
        return allOk;
    }

    /** @return true when the node ended in a state the flow can continue from */
    private boolean runNodeWithRetries(String executionId, FlowNode node, NodeExecutionContext context,
                                       Map<JSON_LOGGER_FIELDS, Object> groupFields) {
        int attempts = Math.max(0, node.getMaxRetries()) + 1;
        NodeOutcome outcome = null;
        Instant nodeStart = Instant.now();

        for (int attempt = 1; attempt <= attempts; attempt++) {
            store.markNodeRunning(executionId, node.getId(), attempt);
            store.log(executionId, "RUNNING", "▸ " + node.getName() + " ("
                    + node.getType() + (attempts > 1 ? ", attempt " + attempt + "/" + attempts : "") + ")",
                    node.getId());
            nodeEvent("node_started", groupFields, node)
                    .field(JSON_LOGGER_FIELDS.nodeStatus, NodeStatus.RUNNING)
                    .field(JSON_LOGGER_FIELDS.attempt, attempt)
                    .field(JSON_LOGGER_FIELDS.maxAttempts, attempts)
                    .info("Node started");

            Instant attemptStart = Instant.now();
            try {
                outcome = executors.forType(node.getType()).execute(node, context);
            }
            catch (Exception e) {
                // An executor that throws is a bug, not an expected failure; record it as one.
                nodeEvent("node_executor_crashed", groupFields, node)
                        .field(JSON_LOGGER_FIELDS.attempt, attempt)
                        .field(JSON_LOGGER_FIELDS.error, e.getMessage())
                        .exception(e)
                        .error("Node executor threw");
                outcome = NodeOutcome.failed(null, null, "Executor error: " + e.getMessage(), null);
            }

            if (outcome.success()) {
                store.markNodeFinished(executionId, node.getId(), NodeStatus.SUCCESS, outcome);
                store.log(executionId, "SUCCESS", "  ✓ " + node.getName(), node.getId());
                nodeOutcomeEvent("node_finished", groupFields, node, outcome, NodeStatus.SUCCESS,
                        attempt, attempts, nodeStart).info("Node succeeded");
                return true;
            }
            if (attempt < attempts) {
                store.log(executionId, "WARN",
                        "  ↻ " + node.getName() + " failed (" + outcome.error() + ") — retrying", node.getId());
                nodeOutcomeEvent("node_attempt_failed", groupFields, node, outcome, NodeStatus.FAILED,
                        attempt, attempts, attemptStart).warn("Node attempt failed — retrying");
            }
        }

        boolean ignored = node.isContinueOnFailure();
        NodeStatus finalStatus = ignored ? NodeStatus.FAILED_IGNORED : NodeStatus.FAILED;
        store.markNodeFinished(executionId, node.getId(), finalStatus, outcome);
        JsonEvent failed = nodeOutcomeEvent("node_finished", groupFields, node, outcome, finalStatus,
                attempts, attempts, nodeStart);
        if (ignored) failed.warn("Node failed — continuing, node is marked continue-on-failure");
        else failed.error("Node failed");
        store.log(executionId, ignored ? "WARN" : "ERROR",
                (ignored ? "  ⚠ " : "  ✗ ") + node.getName() + ": "
                        + (outcome == null ? "failed" : outcome.error())
                        + (ignored ? " (continuing — node is marked continue-on-failure)" : ""),
                node.getId());
        return false;
    }

    /**
     * A node event carrying the run/stage/group it belongs to and the node's own definition —
     * including the type-specific spec (job and parameters as defined, curl command, query) —
     * so one log line is enough to tell what the node was meant to do.
     */
    private JsonEvent nodeEvent(String event, Map<JSON_LOGGER_FIELDS, Object> groupFields, FlowNode node) {
        JsonEvent json = JsonEvent.of(MODULE_NAME.flow_engine, event).fields(groupFields)
                .field(JSON_LOGGER_FIELDS.nodeId, node.getId())
                .field(JSON_LOGGER_FIELDS.nodeName, node.getName())
                .field(JSON_LOGGER_FIELDS.nodeType, node.getType())
                .field(JSON_LOGGER_FIELDS.continueOnFailure, node.isContinueOnFailure())
                .field(JSON_LOGGER_FIELDS.timeoutSeconds, node.getTimeoutSeconds() > 0 ? node.getTimeoutSeconds() : null);
        if (node.getJenkins() != null) {
            json.field(JSON_LOGGER_FIELDS.jobName, node.getJenkins().getJobName())
                    .field(JSON_LOGGER_FIELDS.waitForCompletion, node.getJenkins().isWaitForCompletion());
        }
        if (node.getCurl() != null) {
            json.field(JSON_LOGGER_FIELDS.curlCommand, node.getCurl().getCommand());
        }
        if (node.getDbQuery() != null) {
            json.field(JSON_LOGGER_FIELDS.dbEngine, node.getDbQuery().getEngine())
                    .field(JSON_LOGGER_FIELDS.dbHost, node.getDbQuery().getHost())
                    .field(JSON_LOGGER_FIELDS.dbName, node.getDbQuery().getDatabase())
                    .field(JSON_LOGGER_FIELDS.query, node.getDbQuery().getQuery())
                    .field(JSON_LOGGER_FIELDS.readOnly, node.getDbQuery().isReadOnly());
        }
        return json;
    }

    /** {@link #nodeEvent} plus what the node actually did: resolved request, response, error, timing. */
    private JsonEvent nodeOutcomeEvent(String event, Map<JSON_LOGGER_FIELDS, Object> groupFields, FlowNode node,
                                       NodeOutcome outcome, NodeStatus status, int attempt, int attempts,
                                       Instant since) {
        return nodeEvent(event, groupFields, node)
                .field(JSON_LOGGER_FIELDS.nodeStatus, status)
                .field(JSON_LOGGER_FIELDS.attempt, attempt)
                .field(JSON_LOGGER_FIELDS.maxAttempts, attempts)
                .field(JSON_LOGGER_FIELDS.durationMs, millisSince(since))
                // A Jenkins request is the parameter list as free text, where a JSON value spans
                // lines and cannot be masked reliably. The same parameters are logged structured
                // and masked on the jenkins_triggered event, under the same executionId/nodeId.
                .field(JSON_LOGGER_FIELDS.request, outcome == null || node.getType() == NodeType.JENKINS_JOB
                        ? null : outcome.request())
                .field(JSON_LOGGER_FIELDS.response, outcome == null ? null : outcome.response())
                .field(JSON_LOGGER_FIELDS.error, outcome == null ? null : outcome.error())
                .field(JSON_LOGGER_FIELDS.externalRef, outcome == null ? null : outcome.externalRef());
    }

    private static long millisSince(Instant start) {
        return Duration.between(start, Instant.now()).toMillis();
    }

    private String label(StageType stage) {
        return switch (stage) {
            case PRE_DEPLOYMENT -> "Pre-deployment";
            case DEPLOYMENT -> "Deployment";
            case POST_DEPLOYMENT -> "Post-deployment";
        };
    }

    private java.util.concurrent.ThreadFactory namedThreadFactory(String prefix) {
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + Thread.currentThread().threadId());
            thread.setDaemon(true);
            return thread;
        };
    }
}
