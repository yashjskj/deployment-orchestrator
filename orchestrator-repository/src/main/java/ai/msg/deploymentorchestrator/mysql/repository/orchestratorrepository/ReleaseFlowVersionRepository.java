package ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ReleaseFlowVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;


@Repository
public interface ReleaseFlowVersionRepository extends JpaRepository<ReleaseFlowVersionEntity, Long> {

    List<ReleaseFlowVersionEntity> findAllByFlowIdOrderByVersionDesc(Long flowId);

    Optional<ReleaseFlowVersionEntity> findByFlowIdAndVersion(Long flowId, int version);
}
