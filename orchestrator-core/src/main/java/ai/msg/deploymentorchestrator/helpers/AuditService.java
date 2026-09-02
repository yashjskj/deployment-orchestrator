package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.AuditLogEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;


/**
 * Records privileged actions. Failures here are logged and swallowed on purpose: an audit write
 * that cannot land must not abort the release it was describing.
 */
@RequiredArgsConstructor
@Service
public class AuditService {

    private static final Logger log = LogManager.getLogger(AuditService.class);

    private final AuditLogRepository auditLogRepository;

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void record(AuthUser actor, String action, String entityType, String entityId, String detail) {
        try {
            auditLogRepository.save(AuditLogEntity.builder()
                    .actorEmail(actor == null ? null : actor.getEmail())
                    .action(action)
                    .entityType(entityType)
                    .entityId(entityId)
                    .detail(detail)
                    .createdAt(Instant.now())
                    .build());
        }
        catch (Exception e) {
            log.warn("Audit write failed for {} on {} {}: {}", action, entityType, entityId, e.getMessage());
        }
    }
}
