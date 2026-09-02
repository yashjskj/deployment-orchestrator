package ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.ExecutionLogEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;


@Repository
public interface ExecutionLogRepository extends JpaRepository<ExecutionLogEntity, Long> {

    List<ExecutionLogEntity> findAllByExecutionIdOrderByIdAsc(String executionId, Pageable pageable);

    /** Live tail: only the lines the client has not seen yet. */
    List<ExecutionLogEntity> findAllByExecutionIdAndIdGreaterThanOrderByIdAsc(String executionId, Long afterId,
                                                                             Pageable pageable);
}
