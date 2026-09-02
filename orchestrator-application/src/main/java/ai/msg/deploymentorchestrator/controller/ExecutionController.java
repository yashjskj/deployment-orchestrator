package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.ExecutionHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.DecisionRequest;
import ai.msg.deploymentorchestrator.model.dto.ExecutionDetailDto;
import ai.msg.deploymentorchestrator.model.dto.ExecutionSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.LogEntryDto;
import ai.msg.deploymentorchestrator.model.dto.NodeEditRequest;
import ai.msg.deploymentorchestrator.model.dto.TriggerRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/**
 * Running releases.
 *
 * Everything that changes what a release does — triggering, approving, rejecting, cancelling,
 * passing a gate, retrying, rolling back — is release-manager only. Everyone signed in can watch.
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/executions")
public class ExecutionController {

    private static final Logger log = LogManager.getLogger(ExecutionController.class);

    private static final String CAN_RELEASE = "hasRole('RELEASE_MANAGER')";

    private final ExecutionHelper executionHelper;

    @GetMapping
    public List<ExecutionSummaryDto> list(@RequestParam(required = false) Long flowId,
                                          @RequestParam(defaultValue = "50") int limit) {
        return executionHelper.list(flowId, limit);
    }

    @GetMapping("/{id}")
    public ExecutionDetailDto get(@PathVariable String id) {
        return executionHelper.detail(id);
    }

    /**
     * Log tail. Passing the last id the client already has returns only what is new, which is what
     * keeps polling a long release cheap.
     */
    @GetMapping("/{id}/logs")
    public List<LogEntryDto> logs(@PathVariable String id, @RequestParam(required = false) Long afterId) {
        return executionHelper.logsAfter(id, afterId);
    }

    /** Creates a run of a flow. Lands as PENDING_APPROVAL unless the caller self-approves. */
    @PostMapping("/trigger/{flowId}")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto trigger(@PathVariable Long flowId, @RequestBody(required = false) TriggerRequest request,
                                      @AuthenticationPrincipal AuthUser user) {
        return executionHelper.trigger(flowId, request == null ? new TriggerRequest() : request, user);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto approve(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                      @AuthenticationPrincipal AuthUser user) {
        return executionHelper.approve(id, request, user);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto reject(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                     @AuthenticationPrincipal AuthUser user) {
        return executionHelper.reject(id, request, user);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto cancel(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                     @AuthenticationPrincipal AuthUser user) {
        return executionHelper.cancel(id, request, user);
    }

    /** Passes a manual gate the run is parked at. */
    @PostMapping("/{id}/resume")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto resume(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                     @AuthenticationPrincipal AuthUser user) {
        return executionHelper.resume(id, request, user);
    }

    /** Re-runs the failed nodes of a failed run, leaving the succeeded ones alone. */
    @PostMapping("/{id}/retry")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto retry(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                    @AuthenticationPrincipal AuthUser user) {
        return executionHelper.retry(id, request, user);
    }

    /**
     * Repairs a failed node in place. Optionally retries in the same call, which is the common
     * case: fix the query, run it again.
     */
    @PutMapping("/{id}/nodes/{nodeId}")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto editNode(@PathVariable String id, @PathVariable String nodeId,
                                       @Valid @RequestBody NodeEditRequest request,
                                       @AuthenticationPrincipal AuthUser user) {
        return executionHelper.editNode(id, nodeId, request, user);
    }

    /** Skips a failed node so the release continues past it on the next retry. */
    @PostMapping("/{id}/nodes/{nodeId}/skip")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto skipNode(@PathVariable String id, @PathVariable String nodeId,
                                       @RequestBody(required = false) DecisionRequest request,
                                       @AuthenticationPrincipal AuthUser user) {
        return executionHelper.skipNode(id, nodeId, request, user);
    }

    /** Queues a skipped or failed node again — the undo for an accidental skip. */
    @PostMapping("/{id}/nodes/{nodeId}/reset")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto resetNode(@PathVariable String id, @PathVariable String nodeId,
                                        @RequestBody(required = false) DecisionRequest request,
                                        @AuthenticationPrincipal AuthUser user) {
        return executionHelper.resetNode(id, nodeId, request, user);
    }

    /** Prepares a rollback run from this run's succeeded nodes, in reverse order. */
    @PostMapping("/{id}/rollback")
    @PreAuthorize(CAN_RELEASE)
    public ExecutionDetailDto rollback(@PathVariable String id, @RequestBody(required = false) DecisionRequest request,
                                       @AuthenticationPrincipal AuthUser user) {
        return executionHelper.rollback(id, request, user);
    }
}
