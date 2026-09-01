package ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.ExecutionApprovalEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExecutionApprovalRepository extends JpaRepository<ExecutionApprovalEntity, Long> {

    List<ExecutionApprovalEntity> findAllByExecutionIdOrderByIdAsc(String executionId);
}
