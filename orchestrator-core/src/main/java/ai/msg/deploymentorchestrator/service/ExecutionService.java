package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.exception.ConflictException;
import ai.msg.deploymentorchestrator.exception.NotFoundException;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.DecisionRequest;
import ai.msg.deploymentorchestrator.model.dto.ExecutionDetailDto;
import ai.msg.deploymentorchestrator.model.dto.ExecutionSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.LogEntryDto;
import ai.msg.deploymentorchestrator.model.dto.NodeEditRequest;
import ai.msg.deploymentorchestrator.model.dto.TriggerRequest;
import ai.msg.deploymentorchestrator.model.enums.ExecutionMode;
import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.model.enums.ExecutionType;
import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import ai.msg.deploymentorchestrator.model.enums.NodeStatus;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.FlowExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.NodeExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.ReleaseFlowEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The lifecycle of a run, as opposed to its execution: create, approve, reject, cancel, resume,
 * retry and roll back.
 *
 * Role enforcement lives in the controllers (declaratively, next to the endpoints) — this class
 * enforces *state* rules, which are the ones that would corrupt history if skipped: approving
 * something already running, retrying something that succeeded, rolling back a run that never got
 * anywhere.
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class ExecutionService {

    private final ExecutionStore store;

    private final FlowService flowService;

    private final FlowExecutionEngine engine;

    private final FlowValidator flowValidator;

    private final AuditService auditService;

    // -------------------------------------------------------------- reads

    public List<ExecutionSummaryDto> list(Long flowId, int limit) {
        return store.list(flowId, limit);
    }

    public ExecutionDetailDto detail(String executionId) {
        return store.detail(executionId);
    }

    public List<LogEntryDto> logsAfter(String executionId, Long afterId) {
        return store.logsAfter(executionId, afterId);
    }

    // ----------------------------------------------------------- lifecycle

    /**
     * Creates a run from a flow's current definition.
     *
     * The definition is snapshotted onto the run here, so editing the flow while this run is
     * queued or in flight cannot change what it does.
     */
    public ExecutionDetailDto trigger(Long flowId, TriggerRequest request, AuthUser actor) {
        ReleaseFlowEntity flow = flowService.entity(flowId);

        if (flow.getStatus() != FlowStatus.ACTIVE) {
            throw new ConflictException("Release flow '" + flow.getName() + "' is " + flow.getStatus()
                    + ". Mark it ACTIVE before triggering it.");
        }
        FlowDefinition definition = flow.getDefinition();
        if (definition == null || definition.allNodes().isEmpty()) {
            throw new BadRequestException("Release flow '" + flow.getName() + "' has no nodes to run");
        }

        Map<String, String> metadata = new LinkedHashMap<>();
        if (definition.getMetadata() != null) metadata.putAll(definition.getMetadata());
        if (request != null && request.getMetadata() != null) metadata.putAll(request.getMetadata());

        boolean autoApprove = request != null && request.isAutoApprove();
        FlowExecutionEntity execution = createExecution(
                flow.getId(), flow.getName(), flow.getVersion(), flow.getEnvironment(),
                ExecutionType.DEPLOY, definition, metadata, actor, null,
                autoApprove ? ExecutionStatus.APPROVED : ExecutionStatus.PENDING_APPROVAL,
                autoApprove ? actor.getEmail() : null);

        String comment = request == null ? null : request.getComment();
        store.recordDecision(execution.getId(), "TRIGGER", actor.getEmail(), comment);
        auditService.record(actor, "EXECUTION_TRIGGER", "flow_execution", execution.getId(),
                "flow=" + flow.getName() + " v" + flow.getVersion() + " autoApprove=" + autoApprove);

        if (autoApprove) {
            store.recordDecision(execution.getId(), "APPROVE", actor.getEmail(),
                    "Self-approved at trigger time");
            store.log(execution.getId(), "INFO",
                    "Approved by " + actor.getEmail() + " (self-approved at trigger)", null);
            handOffForExecution(execution.getId());
        }
        else {
            store.log(execution.getId(), "INFO",
                    "Awaiting release manager approval (requested by " + actor.getEmail() + ")", null);
        }
        return store.detail(execution.getId());
    }

    public ExecutionDetailDto approve(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (execution.getStatus() != ExecutionStatus.PENDING_APPROVAL) {
            throw new ConflictException("Execution " + executionId + " is " + execution.getStatus()
                    + " and cannot be approved");
        }

        execution.setStatus(ExecutionStatus.APPROVED);
        execution.setApprovedBy(actor.getEmail());
        store.save(execution);

        store.recordDecision(executionId, "APPROVE", actor.getEmail(), comment(request));
        store.log(executionId, "SUCCESS", "Approved by " + actor.getEmail(), null);
        auditService.record(actor, "EXECUTION_APPROVE", "flow_execution", executionId, comment(request));

        handOffForExecution(executionId);
        return store.detail(executionId);
    }

    public ExecutionDetailDto reject(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (execution.getStatus() != ExecutionStatus.PENDING_APPROVAL) {
            throw new ConflictException("Execution " + executionId + " is " + execution.getStatus()
                    + " and cannot be rejected");
        }

        execution.setStatus(ExecutionStatus.REJECTED);
        execution.setApprovedBy(actor.getEmail());
        execution.setFinishedAt(Instant.now());
        store.save(execution);

        store.recordDecision(executionId, "REJECT", actor.getEmail(), comment(request));
        store.log(executionId, "ERROR", "Rejected by " + actor.getEmail()
                + (comment(request) == null ? "" : ": " + comment(request)), null);
        auditService.record(actor, "EXECUTION_REJECT", "flow_execution", executionId, comment(request));
        return store.detail(executionId);
    }

    /**
     * Stops a run. A run that has not started is terminated immediately; a running one is asked to
     * stop and does so after the node currently in flight finishes, because an already-triggered
     * Jenkins build cannot be recalled.
     */
    public ExecutionDetailDto cancel(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (execution.getStatus().isTerminal()) {
            throw new ConflictException("Execution " + executionId + " already finished as "
                    + execution.getStatus());
        }

        store.recordDecision(executionId, "CANCEL", actor.getEmail(), comment(request));
        auditService.record(actor, "EXECUTION_CANCEL", "flow_execution", executionId, comment(request));

        if (execution.getStatus() == ExecutionStatus.RUNNING) {
            engine.requestCancel(executionId);
            store.log(executionId, "WARN", "Cancellation requested by " + actor.getEmail()
                    + " — stopping after the node currently in flight", null);
        }
        else {
            execution.setStatus(ExecutionStatus.CANCELLED);
            execution.setFinishedAt(Instant.now());
            store.save(execution);
            store.log(executionId, "WARN", "Cancelled by " + actor.getEmail(), null);
        }
        return store.detail(executionId);
    }

    /** Passes a manual gate and continues the run. */
    public ExecutionDetailDto resume(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (execution.getStatus() != ExecutionStatus.PAUSED) {
            throw new ConflictException("Execution " + executionId + " is " + execution.getStatus()
                    + " and is not waiting at a gate");
        }

        List<NodeExecutionEntity> waiting = store.nodes(executionId).stream()
                .filter(node -> node.getStatus() == NodeStatus.WAITING_APPROVAL)
                .toList();
        for (NodeExecutionEntity gate : waiting) {
            store.markNodeFinished(executionId, gate.getNodeId(), NodeStatus.SUCCESS, null);
            store.log(executionId, "SUCCESS",
                    "Gate '" + gate.getNodeName() + "' passed by " + actor.getEmail(), gate.getNodeId());
        }

        execution.setStatus(ExecutionStatus.APPROVED);
        store.save(execution);

        store.recordDecision(executionId, "RESUME", actor.getEmail(), comment(request));
        auditService.record(actor, "EXECUTION_RESUME", "flow_execution", executionId, comment(request));

        handOffForExecution(executionId);
        return store.detail(executionId);
    }

    /**
     * Resumes a failed run from its failed node.
     *
     * Nothing is re-run that already succeeded: failed nodes are reset to PENDING and the engine's
     * own per-node skip rule leaves the successful ones alone. The attempt counter is bumped so
     * the history shows how many passes it took.
     */
    public ExecutionDetailDto retry(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (!execution.getStatus().isRetryable()) {
            throw new ConflictException("Execution " + executionId + " is " + execution.getStatus()
                    + " and cannot be retried");
        }

        List<NodeExecutionEntity> failed = store.nodes(executionId).stream()
                .filter(node -> node.getStatus() == NodeStatus.FAILED || node.getStatus() == NodeStatus.RUNNING)
                .toList();
        for (NodeExecutionEntity node : failed) {
            store.markNodeStatus(executionId, node.getNodeId(), NodeStatus.PENDING);
        }

        execution.setAttempt(execution.getAttempt() + 1);
        execution.setStatus(ExecutionStatus.APPROVED);
        execution.setFinishedAt(null);
        store.save(execution);

        store.recordDecision(executionId, "RETRY", actor.getEmail(), comment(request));
        store.log(executionId, "INFO", "Retry requested by " + actor.getEmail() + " — "
                + failed.size() + " failed node(s) will re-run, succeeded nodes will not", null);
        auditService.record(actor, "EXECUTION_RETRY", "flow_execution", executionId,
                "attempt=" + execution.getAttempt() + " resetNodes=" + failed.size());

        handOffForExecution(executionId);
        return store.detail(executionId);
    }

    /**
     * Repairs a failed node in place, so a release stuck on a typo can be fixed forward.
     *
     * Only a node that has not successfully run may be edited — amending a node that already
     * executed would make the stored history a lie about what was done to production. The node's id
     * is preserved so its own record, including the failed attempt's request and response, stays
     * attached to it.
     */
    public ExecutionDetailDto editNode(String executionId, String nodeId, NodeEditRequest request,
                                       AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        NodeExecutionEntity existing = requireEditableNode(execution, nodeId, "edited");

        FlowNode replacement = request.getNode();
        if (replacement == null) throw new BadRequestException("No node supplied");
        // The path decides the identity, not the payload.
        replacement.setId(nodeId);

        ExecutionStore.NodeLocation location = store
                .replaceNodeInSnapshot(executionId, nodeId, replacement)
                .orElseThrow(() -> new NotFoundException(
                        "Node " + nodeId + " is not part of execution " + executionId));

        // Validate against the location it actually occupies, then write the normalised node back
        // so ids and defaults the validator filled in are the ones that get stored.
        flowValidator.validateSingleNode(replacement, location.stage(), location.groupName());
        store.replaceNodeInSnapshot(executionId, nodeId, replacement);
        store.relabelNode(executionId, nodeId, replacement.getName(), replacement.getType());

        store.log(executionId, "WARN", "✎ Node '" + existing.getNodeName() + "' was edited by "
                + actor.getEmail() + (replacement.getName() != null
                        && !replacement.getName().equals(existing.getNodeName())
                        ? " and renamed to '" + replacement.getName() + "'" : "")
                + (comment(request.getComment()) == null ? "" : ": " + comment(request.getComment())), nodeId);
        auditService.record(actor, "EXECUTION_NODE_EDIT", "flow_execution", executionId,
                "node=" + nodeId + " type=" + replacement.getType());

        if (request.isRetryNow()) {
            return retry(executionId, decisionWith("Retried after editing '" + replacement.getName() + "'"), actor);
        }
        // Clear the failure so the node is queued for the next retry.
        store.markNodeStatus(executionId, nodeId, NodeStatus.PENDING);
        return store.detail(executionId);
    }

    /**
     * Skips a failed node so the release can continue past it.
     *
     * SKIPPED counts as terminal-successful, which is what makes the engine step over it on the
     * next retry — the same rule that stops a succeeded node being re-run. Recorded loudly, because
     * "we shipped without this step" is exactly the kind of decision that needs to be visible
     * afterwards.
     */
    public ExecutionDetailDto skipNode(String executionId, String nodeId, DecisionRequest request,
                                       AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        NodeExecutionEntity existing = requireEditableNode(execution, nodeId, "skipped");

        store.markNodeStatus(executionId, nodeId, NodeStatus.SKIPPED);
        store.log(executionId, "WARN", "⏭ Node '" + existing.getNodeName() + "' was skipped by "
                + actor.getEmail() + " — the release will continue past it"
                + (comment(request) == null ? "" : ": " + comment(request)), nodeId);
        auditService.record(actor, "EXECUTION_NODE_SKIP", "flow_execution", executionId, "node=" + nodeId);
        return store.detail(executionId);
    }

    /** Puts a skipped or failed node back in the queue — the undo for an accidental skip. */
    public ExecutionDetailDto resetNode(String executionId, String nodeId, DecisionRequest request,
                                        AuthUser actor) {
        FlowExecutionEntity execution = store.require(executionId);
        if (!execution.getStatus().isRetryable() && !execution.getStatus().isTerminal()) {
            throw new ConflictException("Execution " + executionId + " is " + execution.getStatus()
                    + "; wait for it to stop before changing its nodes");
        }
        NodeExecutionEntity existing = store.node(executionId, nodeId)
                .orElseThrow(() -> new NotFoundException("Execution " + executionId + " has no node " + nodeId));
        if (existing.getStatus() == NodeStatus.SUCCESS) {
            throw new ConflictException("Node '" + existing.getNodeName()
                    + "' already succeeded; re-running it would misrepresent what this release did");
        }
        if (existing.getStatus() == NodeStatus.RUNNING) {
            throw new ConflictException("Node '" + existing.getNodeName() + "' is still running");
        }

        store.markNodeStatus(executionId, nodeId, NodeStatus.PENDING);
        store.log(executionId, "INFO", "↺ Node '" + existing.getNodeName() + "' was queued again by "
                + actor.getEmail() + (comment(request) == null ? "" : ": " + comment(request)), nodeId);
        auditService.record(actor, "EXECUTION_NODE_RESET", "flow_execution", executionId, "node=" + nodeId);
        return store.detail(executionId);
    }

    /**
     * A node may only be edited or skipped while its release is stopped and the node itself has not
     * succeeded. Both halves matter: touching a node of a running release would race the engine,
     * and touching a succeeded one would rewrite history.
     */
    private NodeExecutionEntity requireEditableNode(FlowExecutionEntity execution, String nodeId, String verb) {
        if (execution.getStatus() == ExecutionStatus.RUNNING) {
            throw new ConflictException("Execution " + execution.getId()
                    + " is still running; cancel it or wait for it to stop before a node can be " + verb);
        }
        if (execution.getStatus() == ExecutionStatus.SUCCESS) {
            throw new ConflictException("Execution " + execution.getId()
                    + " already succeeded; nothing in it can be " + verb);
        }
        NodeExecutionEntity node = store.node(execution.getId(), nodeId)
                .orElseThrow(() -> new NotFoundException(
                        "Execution " + execution.getId() + " has no node " + nodeId));
        if (node.getStatus() == NodeStatus.SUCCESS) {
            throw new ConflictException("Node '" + node.getNodeName() + "' already succeeded and cannot be "
                    + verb + "; edit the flow itself if the next release needs it changed");
        }
        if (node.getStatus() == NodeStatus.RUNNING) {
            throw new ConflictException("Node '" + node.getNodeName() + "' is still running");
        }
        return node;
    }

    private DecisionRequest decisionWith(String comment) {
        DecisionRequest request = new DecisionRequest();
        request.setComment(comment);
        return request;
    }

    private String comment(String raw) {
        return raw == null || raw.isBlank() ? null : raw;
    }

    /**
     * Builds and queues a rollback of a finished run.
     *
     * Only nodes that actually succeeded contribute, and they contribute their declared rollback
     * action, in reverse order, each in its own sequential group. Reverse order is the point: if
     * the release migrated a schema and then deployed, undoing has to redeploy the old build before
     * reverting the schema, not after.
     *
     * The rollback is a run in its own right — a separate row with its own approval and node
     * history, linked to its parent — rather than a mutation of the original. Rewriting the
     * original would destroy the record of what went wrong.
     */
    public ExecutionDetailDto rollback(String executionId, DecisionRequest request, AuthUser actor) {
        FlowExecutionEntity parent = store.require(executionId);
        if (!parent.getStatus().isTerminal()) {
            throw new ConflictException("Execution " + executionId + " is still " + parent.getStatus()
                    + " — cancel or let it finish before rolling back");
        }
        if (parent.getExecutionType() == ExecutionType.ROLLBACK) {
            throw new ConflictException("Execution " + executionId + " is itself a rollback");
        }

        FlowDefinition parentDefinition = parent.definitionOrEmpty();
        Map<String, FlowNode> byId = new LinkedHashMap<>();
        for (FlowNode node : parentDefinition.allNodes()) byId.put(node.getId(), node);

        // Reverse execution order, which is the order the node rows were created in.
        List<NodeExecutionEntity> succeeded = store.nodes(executionId).stream()
                .filter(node -> node.getStatus() == NodeStatus.SUCCESS)
                .sorted(Comparator.comparing(NodeExecutionEntity::getId).reversed())
                .toList();

        List<NodeGroup> groups = new ArrayList<>();
        for (NodeExecutionEntity done : succeeded) {
            FlowNode original = byId.get(done.getNodeId());
            if (original == null || original.getRollback() == null) continue;

            NodeGroup group = new NodeGroup();
            group.setId("rbgrp-" + done.getNodeId());
            group.setName("Undo " + original.getName());
            group.setMode(ExecutionMode.SEQUENTIAL);
            group.setNodes(List.of(copyForRollback(original)));
            groups.add(group);
        }

        if (groups.isEmpty()) {
            throw new BadRequestException("None of the nodes that succeeded in " + executionId
                    + " declare a rollback action, so there is nothing to roll back. "
                    + "Add rollback actions to the flow's nodes and the option becomes available.");
        }

        FlowStage rollbackStage = new FlowStage();
        rollbackStage.setStage(StageType.DEPLOYMENT);
        rollbackStage.setGroups(groups);

        FlowDefinition rollbackDefinition = new FlowDefinition();
        rollbackDefinition.setStages(List.of(rollbackStage));
        rollbackDefinition.setMetadata(parentDefinition.getMetadata());
        rollbackDefinition.setSlackWebhookUrl(parentDefinition.getSlackWebhookUrl());

        FlowExecutionEntity rollback = createExecution(
                parent.getFlowId(), "Rollback: " + parent.getFlowName(), parent.getFlowVersion(),
                parent.getEnvironment(), ExecutionType.ROLLBACK, rollbackDefinition,
                parent.getMetadata(), actor, parent.getId(),
                ExecutionStatus.PENDING_APPROVAL, null);

        store.recordDecision(rollback.getId(), "ROLLBACK", actor.getEmail(), comment(request));
        store.log(rollback.getId(), "INFO", "Rollback of " + parent.getId() + " prepared by "
                + actor.getEmail() + " — " + groups.size()
                + " node(s) will be undone in reverse order. Awaiting approval.", null);
        store.log(parent.getId(), "WARN", "Rollback " + rollback.getId() + " created by " + actor.getEmail(), null);
        auditService.record(actor, "EXECUTION_ROLLBACK", "flow_execution", rollback.getId(),
                "parent=" + parent.getId() + " nodes=" + groups.size());

        return store.detail(rollback.getId());
    }

    // ---------------------------------------------------------- internals

    private FlowExecutionEntity createExecution(Long flowId, String flowName, int flowVersion, String environment,
                                                ExecutionType type, FlowDefinition definition,
                                                Map<String, String> metadata, AuthUser actor,
                                                String parentExecutionId, ExecutionStatus status,
                                                String approvedBy) {
        Instant now = Instant.now();
        String id = "exec-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);

        FlowExecutionEntity execution = store.save(FlowExecutionEntity.builder()
                .id(id)
                .flowId(flowId)
                .flowName(flowName)
                .flowVersion(flowVersion)
                .environment(environment)
                .executionType(type)
                .status(status)
                .definitionSnapshot(definition)
                .metadata(metadata == null ? new LinkedHashMap<>() : new LinkedHashMap<>(metadata))
                .triggeredBy(actor == null ? "system" : actor.getEmail())
                .approvedBy(approvedBy)
                .attempt(1)
                .parentExecutionId(parentExecutionId)
                .createdAt(now)
                .updatedAt(now)
                .build());

        // Plan rows up front so the execution view shows every node — and its stage and group —
        // before anything has run, rather than materialising the flow as it goes.
        for (FlowStage stage : definition.orderedStages()) {
            List<NodeGroup> groups = stage.getGroups() == null ? List.of() : stage.getGroups();
            for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
                NodeGroup group = groups.get(groupIndex);
                for (FlowNode node : group.getNodes() == null ? List.<FlowNode>of() : group.getNodes()) {
                    store.createPlannedNode(id, node, stage.getStage(), groupIndex, group.getName());
                }
            }
        }
        return execution;
    }

    /**
     * A rollback node reuses the original's declared rollback spec but gets its own id, so its
     * history is separate from the node it undoes.
     */
    private FlowNode copyForRollback(FlowNode original) {
        FlowNode source = original.getRollback();
        FlowNode node = new FlowNode();
        node.setId("rb-" + original.getId());
        node.setName(source.getName() == null || source.getName().isBlank()
                ? "Undo " + original.getName()
                : source.getName());
        node.setType(source.getType());
        node.setJenkins(source.getJenkins());
        node.setCurl(source.getCurl());
        node.setDbQuery(source.getDbQuery());
        node.setEnabled(true);
        node.setContinueOnFailure(source.isContinueOnFailure());
        node.setMaxRetries(source.getMaxRetries());
        node.setTimeoutSeconds(source.getTimeoutSeconds());
        return node;
    }

    /**
     * Starts an APPROVED run.
     *
     * Claiming it here rather than leaving it for the queue sweep is what makes an approval feel
     * instant. Losing the claim is not an error: it means another replica got there first, which
     * is exactly what the atomic claim is for.
     */
    private void handOffForExecution(String executionId) {
        if (!engine.claimAndStart(executionId)) {
            store.log(executionId, "INFO", "Already claimed by another orchestrator instance", null);
        }
    }

    private String comment(DecisionRequest request) {
        return request == null ? null : Optional.ofNullable(request.getComment())
                .filter(value -> !value.isBlank())
                .orElse(null);
    }
}
