package ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository;

import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.FlowExecutionEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;


@Repository
public interface FlowExecutionRepository extends JpaRepository<FlowExecutionEntity, String> {

    /** Newest first — backs the releases/history list. */
    List<FlowExecutionEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);

    List<FlowExecutionEntity> findAllByFlowIdOrderByCreatedAtDesc(Long flowId, Pageable pageable);

    List<FlowExecutionEntity> findAllByStatusOrderByCreatedAtAsc(ExecutionStatus status);

    /**
     * Atomically take ownership of a run that is ready to execute.
     *
     * This is the whole concurrency story. The instance handling an approval starts the run
     * directly, and every instance's queue sweep also looks for approved runs; they all call this
     * and the affected-row count tells the losers to walk away. Without it, two replicas could
     * execute the same release — the reason the service needs no separate execution tier.
     *
     * @return 1 if this caller won the claim, 0 if somebody else already had it
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE FlowExecutionEntity e
               SET e.status = ai.msg.deploymentorchestrator.model.enums.ExecutionStatus.RUNNING,
                   e.startedAt = COALESCE(e.startedAt, :now),
                   e.updatedAt = :now
             WHERE e.id = :id
               AND e.status IN (ai.msg.deploymentorchestrator.model.enums.ExecutionStatus.APPROVED,
                                ai.msg.deploymentorchestrator.model.enums.ExecutionStatus.PAUSED)
            """)
    int claimForExecution(@Param("id") String id, @Param("now") Instant now);

    /** Retention sweep. Node executions, logs and approvals cascade from the FK. */
    @Modifying
    @Query("DELETE FROM FlowExecutionEntity e WHERE e.finishedAt IS NOT NULL AND e.finishedAt < :cutoff")
    int deleteFinishedBefore(@Param("cutoff") Instant cutoff);

    /**
     * Runs that claim to be RUNNING but have not been touched recently.
     *
     * The engine heartbeats every run it is driving, so a stale timestamp means the instance that
     * claimed it is gone. The staleness window is what distinguishes that from a long Jenkins
     * build, which is why this is not simply "every RUNNING row" — reaping those on startup would
     * kill the live releases of every other instance in the deployment.
     */
    @Query("""
            SELECT e FROM FlowExecutionEntity e
             WHERE e.status = ai.msg.deploymentorchestrator.model.enums.ExecutionStatus.RUNNING
               AND e.updatedAt < :cutoff
            """)
    List<FlowExecutionEntity> findStaleRunning(@Param("cutoff") Instant cutoff);

    /** Heartbeat for the runs an engine is currently driving. */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE FlowExecutionEntity e SET e.updatedAt = :now WHERE e.id IN :ids")
    int touch(@Param("ids") Collection<String> ids, @Param("now") Instant now);
}
