package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.FlowHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.CloneFlowRequest;
import ai.msg.deploymentorchestrator.model.dto.FlowDto;
import ai.msg.deploymentorchestrator.model.dto.FlowSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.FlowVersionDto;
import ai.msg.deploymentorchestrator.model.dto.SaveFlowRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/**
 * Designing release flows.
 *
 * Reading is open to every signed-in role; changing anything requires SRE or release manager, per
 * the access model.
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/flows")
public class FlowController {

    private static final Logger log = LogManager.getLogger(FlowController.class);

    private static final String CAN_EDIT = "hasAnyRole('SRE', 'RELEASE_MANAGER')";

    private final FlowHelper flowHelper;

    @GetMapping
    public List<FlowSummaryDto> list() {
        return flowHelper.list();
    }

    @GetMapping("/{id}")
    public FlowDto get(@PathVariable Long id) {
        return flowHelper.get(id);
    }

    @PostMapping
    @PreAuthorize(CAN_EDIT)
    public FlowDto create(@Valid @RequestBody SaveFlowRequest request,
                          @AuthenticationPrincipal AuthUser user) {
        return flowHelper.create(request, user);
    }

    @PutMapping("/{id}")
    @PreAuthorize(CAN_EDIT)
    public FlowDto update(@PathVariable Long id, @Valid @RequestBody SaveFlowRequest request,
                          @AuthenticationPrincipal AuthUser user) {
        return flowHelper.update(id, request, user);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(CAN_EDIT)
    public void delete(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        flowHelper.delete(id, user);
    }

    /** A new DRAFT flow with this one's current definition, under a new name. */
    @PostMapping("/{id}/clone")
    @PreAuthorize(CAN_EDIT)
    public FlowDto cloneFlow(@PathVariable Long id, @Valid @RequestBody CloneFlowRequest request,
                             @AuthenticationPrincipal AuthUser user) {
        return flowHelper.cloneFlow(id, request, user);
    }

    @GetMapping("/{id}/versions")
    public List<FlowVersionDto> versions(@PathVariable Long id) {
        return flowHelper.versions(id);
    }

    /** Brings an old definition back as a new version, for undoing a bad edit. */
    @PostMapping("/{id}/versions/{version}/restore")
    @PreAuthorize(CAN_EDIT)
    public FlowDto restoreVersion(@PathVariable Long id, @PathVariable int version,
                                  @AuthenticationPrincipal AuthUser user) {
        return flowHelper.restoreVersion(id, version, user);
    }
}
