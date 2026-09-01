package ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository;

import ai.msg.deploymentorchestrator.model.enums.FlowStatus;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.ReleaseFlowEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReleaseFlowRepository extends JpaRepository<ReleaseFlowEntity, Long> {

    Optional<ReleaseFlowEntity> findByName(String name);

    boolean existsByName(String name);

    List<ReleaseFlowEntity> findAllByOrderByUpdatedAtDesc();

    List<ReleaseFlowEntity> findAllByStatusOrderByUpdatedAtDesc(FlowStatus status);
}
