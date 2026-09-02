package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.DecisionRequest;
import ai.msg.deploymentorchestrator.model.dto.ExecutionDetailDto;
import ai.msg.deploymentorchestrator.model.dto.ExecutionSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.LogEntryDto;
import ai.msg.deploymentorchestrator.model.dto.NodeEditRequest;
import ai.msg.deploymentorchestrator.model.dto.TriggerRequest;

import java.util.List;


/**
 * The lifecycle of a run, as opposed to its execution: create, approve, reject, cancel, resume,
 * retry and roll back.
 *
 * Role enforcement lives in the controllers (declaratively, next to the endpoints) — the
 * implementation enforces *state* rules, which are the ones that would corrupt history if skipped:
 * approving something already running, retrying something that succeeded, rolling back a run that
 * never got anywhere.
 */
public interface ExecutionHelper {

    List<ExecutionSummaryDto> list(Long flowId, int limit);

    ExecutionDetailDto detail(String executionId);

    List<LogEntryDto> logsAfter(String executionId, Long afterId);

    /**
     * Creates a run from a flow's current definition.
     *
     * The definition is snapshotted onto the run here, so editing the flow while this run is
     * queued or in flight cannot change what it does.
     */
    ExecutionDetailDto trigger(Long flowId, TriggerRequest request, AuthUser actor);

    ExecutionDetailDto approve(String executionId, DecisionRequest request, AuthUser actor);

    ExecutionDetailDto reject(String executionId, DecisionRequest request, AuthUser actor);

    /**
     * Stops a run. A run that has not started is terminated immediately; a running one is asked to
     * stop and does so after the node currently in flight finishes, because an already-triggered
     * Jenkins build cannot be recalled.
     */
    ExecutionDetailDto cancel(String executionId, DecisionRequest request, AuthUser actor);

    /** Passes a manual gate and continues the run. */
    ExecutionDetailDto resume(String executionId, DecisionRequest request, AuthUser actor);

    /**
     * Resumes a failed run from its failed node.
     *
     * Nothing is re-run that already succeeded: failed nodes are reset to PENDING and the engine's
     * own per-node skip rule leaves the successful ones alone. The attempt counter is bumped so
     * the history shows how many passes it took.
     */
    ExecutionDetailDto retry(String executionId, DecisionRequest request, AuthUser actor);

    /**
     * Repairs a failed node in place, so a release stuck on a typo can be fixed forward.
     *
     * Only a node that has not successfully run may be edited — amending a node that already
     * executed would make the stored history a lie about what was done to production. The node's id
     * is preserved so its own record, including the failed attempt's request and response, stays
     * attached to it.
     */
    ExecutionDetailDto editNode(String executionId, String nodeId, NodeEditRequest request,
                                AuthUser actor);

    /**
     * Skips a failed node so the release can continue past it.
     *
     * SKIPPED counts as terminal-successful, which is what makes the engine step over it on the
     * next retry — the same rule that stops a succeeded node being re-run. Recorded loudly, because
     * "we shipped without this step" is exactly the kind of decision that needs to be visible
     * afterwards.
     */
    ExecutionDetailDto skipNode(String executionId, String nodeId, DecisionRequest request,
                                AuthUser actor);

    /** Puts a skipped or failed node back in the queue — the undo for an accidental skip. */
    ExecutionDetailDto resetNode(String executionId, String nodeId, DecisionRequest request,
                                 AuthUser actor);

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
    ExecutionDetailDto rollback(String executionId, DecisionRequest request, AuthUser actor);
}
