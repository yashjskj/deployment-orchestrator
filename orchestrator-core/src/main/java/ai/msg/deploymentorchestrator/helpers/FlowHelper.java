package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.CloneFlowRequest;
import ai.msg.deploymentorchestrator.model.dto.FlowDto;
import ai.msg.deploymentorchestrator.model.dto.FlowSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.FlowVersionDto;
import ai.msg.deploymentorchestrator.model.dto.SaveFlowRequest;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ReleaseFlowEntity;

import java.util.List;


/**
 * CRUD for release flows, with a version snapshot on every change.
 *
 * The snapshot is taken *before* overwriting, so {@code release_flow_version} holds the states the
 * flow has left behind and {@code release_flow} holds the current one. Restoring is then just
 * another save whose definition comes from an old row, which keeps the history linear — no branch
 * to reason about when someone restores twice.
 */
public interface FlowHelper {

    List<FlowSummaryDto> list();

    FlowDto get(Long id);

    /** The entity itself, for callers that need the stored definition rather than the DTO. */
    ReleaseFlowEntity entity(Long id);

    FlowDto create(SaveFlowRequest request, AuthUser actor);

    FlowDto update(Long id, SaveFlowRequest request, AuthUser actor);

    void delete(Long id, AuthUser actor);

    /**
     * Creates a new DRAFT flow carrying a copy of another flow's current definition under a new
     * name. The copy starts at version 1 with no history of its own.
     */
    FlowDto cloneFlow(Long id, CloneFlowRequest request, AuthUser actor);

    List<FlowVersionDto> versions(Long id);

    /** Restores an old definition as a new version, rather than rewinding the version counter. */
    FlowDto restoreVersion(Long id, int version, AuthUser actor);
}
