package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.exception.NotFoundException;
import ai.msg.deploymentorchestrator.helpers.AuditService;
import ai.msg.deploymentorchestrator.helpers.FlowHelper;
import ai.msg.deploymentorchestrator.helpers.FlowValidator;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.CloneFlowRequest;
import ai.msg.deploymentorchestrator.model.dto.FlowDto;
import ai.msg.deploymentorchestrator.model.dto.FlowSummaryDto;
import ai.msg.deploymentorchestrator.model.dto.FlowVersionDto;
import ai.msg.deploymentorchestrator.model.dto.SaveFlowRequest;
import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ReleaseFlowEntity;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ReleaseFlowVersionEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.ReleaseFlowRepository;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.ReleaseFlowVersionRepository;
import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;


@RequiredArgsConstructor
@Component
public class FlowHelperImpl implements FlowHelper {

    private static final Logger log = LogManager.getLogger(FlowHelperImpl.class);

    private final ReleaseFlowRepository flowRepository;

    private final ReleaseFlowVersionRepository versionRepository;

    private final FlowValidator validator;

    private final AuditService auditService;

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<FlowSummaryDto> list() {
        return flowRepository.findAllByOrderByUpdatedAtDesc().stream()
                .map(ReleaseFlowEntity::toSummary)
                .toList();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public FlowDto get(Long id) {
        return entity(id).toDto();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public ReleaseFlowEntity entity(Long id) {
        return flowRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("No such release flow: " + id));
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public FlowDto create(SaveFlowRequest request, AuthUser actor) {
        String name = request.getName().trim();
        if (flowRepository.existsByName(name)) {
            throw new BadRequestException("A release flow named '" + name + "' already exists");
        }

        FlowDefinition definition = validator.validateAndNormalize(
                request.getDefinition() == null ? new FlowDefinition() : request.getDefinition());

        Instant now = Instant.now();
        ReleaseFlowEntity saved = flowRepository.save(ReleaseFlowEntity.builder()
                .name(name)
                .description(request.getDescription())
                .environment(request.getEnvironment())
                .status(request.getStatus() == null ? FlowStatus.DRAFT : request.getStatus())
                .version(1)
                .definition(definition)
                .createdBy(actorEmail(actor))
                .updatedBy(actorEmail(actor))
                .createdAt(now)
                .updatedAt(now)
                .build());

        auditService.record(actor, "FLOW_CREATE", "release_flow", String.valueOf(saved.getId()),
                "name=" + name + " nodes=" + definition.allNodes().size());
        log.info("Release flow '{}' created by {}", name, actorEmail(actor));
        return saved.toDto();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public FlowDto update(Long id, SaveFlowRequest request, AuthUser actor) {
        ReleaseFlowEntity entity = entity(id);

        String name = request.getName().trim();
        if (!name.equalsIgnoreCase(entity.getName()) && flowRepository.existsByName(name)) {
            throw new BadRequestException("A release flow named '" + name + "' already exists");
        }

        FlowDefinition definition = validator.validateAndNormalize(
                request.getDefinition() == null ? new FlowDefinition() : request.getDefinition());

        // Snapshot what is being replaced before overwriting it.
        snapshot(entity, actor);

        Instant now = Instant.now();
        entity.setName(name);
        entity.setDescription(request.getDescription());
        entity.setEnvironment(request.getEnvironment());
        if (request.getStatus() != null) entity.setStatus(request.getStatus());
        entity.setDefinition(definition);
        entity.setVersion(entity.getVersion() + 1);
        entity.setUpdatedBy(actorEmail(actor));
        entity.setUpdatedAt(now);

        ReleaseFlowEntity saved = flowRepository.save(entity);
        auditService.record(actor, "FLOW_UPDATE", "release_flow", String.valueOf(id),
                "version=" + saved.getVersion() + " nodes=" + definition.allNodes().size());
        log.info("Release flow '{}' updated to version {} by {}", name, saved.getVersion(), actorEmail(actor));
        return saved.toDto();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void delete(Long id, AuthUser actor) {
        ReleaseFlowEntity entity = entity(id);
        flowRepository.delete(entity);
        auditService.record(actor, "FLOW_DELETE", "release_flow", String.valueOf(id), "name=" + entity.getName());
        log.info("Release flow '{}' deleted by {}", entity.getName(), actorEmail(actor));
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public FlowDto cloneFlow(Long id, CloneFlowRequest request, AuthUser actor) {
        ReleaseFlowEntity source = entity(id);

        // A deep copy, not the source's instance: validateAndNormalize may adjust the definition
        // in place, and the source entity is managed, so touching its object could rewrite it.
        FlowDefinition definition = ObjectMapperConfig.internalMapper()
                .convertValue(source.getDefinition(), FlowDefinition.class);

        SaveFlowRequest copy = new SaveFlowRequest();
        copy.setName(request.getName());
        copy.setDescription(request.getDescription());
        copy.setEnvironment(request.getEnvironment());
        // Always a draft: a clone is a starting point, and must not be triggerable before
        // someone has looked at what was renamed.
        copy.setStatus(FlowStatus.DRAFT);
        copy.setDefinition(definition);

        FlowDto created = create(copy, actor);
        auditService.record(actor, "FLOW_CLONE", "release_flow", String.valueOf(created.getId()),
                "from=" + id + " version=" + source.getVersion());
        log.info("Release flow '{}' cloned from '{}' by {}", created.getName(), source.getName(), actorEmail(actor));
        return created;
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<FlowVersionDto> versions(Long id) {
        entity(id);
        return versionRepository.findAllByFlowIdOrderByVersionDesc(id).stream()
                .map(ReleaseFlowVersionEntity::toDto)
                .toList();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public FlowDto restoreVersion(Long id, int version, AuthUser actor) {
        ReleaseFlowEntity entity = entity(id);
        ReleaseFlowVersionEntity target = versionRepository.findByFlowIdAndVersion(id, version)
                .orElseThrow(() -> new NotFoundException(
                        "Release flow " + id + " has no stored version " + version));

        snapshot(entity, actor);

        entity.setDefinition(target.getDefinition());
        entity.setVersion(entity.getVersion() + 1);
        entity.setUpdatedBy(actorEmail(actor));
        entity.setUpdatedAt(Instant.now());

        ReleaseFlowEntity saved = flowRepository.save(entity);
        auditService.record(actor, "FLOW_RESTORE", "release_flow", String.valueOf(id),
                "restored=" + version + " as=" + saved.getVersion());
        return saved.toDto();
    }

    private void snapshot(ReleaseFlowEntity entity, AuthUser actor) {
        // Re-saving the same version would violate uk_flow_version; skip rather than fail, which
        // happens when a restore and an edit land on the same version number.
        if (versionRepository.findByFlowIdAndVersion(entity.getId(), entity.getVersion()).isPresent()) return;

        versionRepository.save(ReleaseFlowVersionEntity.builder()
                .flowId(entity.getId())
                .version(entity.getVersion())
                .definition(entity.getDefinition())
                .createdBy(actorEmail(actor))
                .createdAt(Instant.now())
                .build());
    }

    private String actorEmail(AuthUser actor) {
        return actor == null ? "system" : actor.getEmail();
    }
}
