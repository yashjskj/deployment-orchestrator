package ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.NodeExecutionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NodeExecutionRepository extends JpaRepository<NodeExecutionEntity, Long> {

    List<NodeExecutionEntity> findAllByExecutionIdOrderByIdAsc(String executionId);

    Optional<NodeExecutionEntity> findByExecutionIdAndNodeId(String executionId, String nodeId);
}
