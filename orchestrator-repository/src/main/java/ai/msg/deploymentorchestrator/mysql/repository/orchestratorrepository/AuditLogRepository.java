package ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.AuditLogEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLogEntity, Long> {

    List<AuditLogEntity> findAllByOrderByIdDesc(Pageable pageable);
}
