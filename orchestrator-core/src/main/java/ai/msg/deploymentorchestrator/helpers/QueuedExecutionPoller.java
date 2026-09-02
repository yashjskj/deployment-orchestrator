package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.FlowExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.FlowExecutionRepository;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;


/**
 * Safety net for APPROVED runs that nobody is driving.
 *
 * An approval hands its run straight to the engine, so in the normal case this poller finds
 * nothing. It earns its keep when the instance that approved a run dies before starting it, or
 * when a replica is rolled while a run is queued — without it, such a run would sit APPROVED
 * forever with no indication that nothing was going to happen.
 *
 * Every replica polling is safe precisely because claiming is an atomic conditional UPDATE: the
 * pollers and the direct hand-off all race for the same row and exactly one wins.
 */
@RequiredArgsConstructor
@Service
public class QueuedExecutionPoller {

    private static final Logger log = LogManager.getLogger(QueuedExecutionPoller.class);

    private final FlowExecutionRepository executionRepository;

    private final FlowExecutionEngine engine;

    @Scheduled(fixedDelayString = "${orchestrator.execution.queue-poll-interval-ms:5000}",
               initialDelayString = "${orchestrator.execution.queue-poll-interval-ms:5000}")
    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public void pollApprovedExecutions() {
        try {
            List<FlowExecutionEntity> approved =
                    executionRepository.findAllByStatusOrderByCreatedAtAsc(ExecutionStatus.APPROVED);
            for (FlowExecutionEntity execution : approved) {
                if (engine.claimAndStart(execution.getId())) {
                    log.info("Picked up approved execution {} ({})", execution.getId(), execution.getFlowName());
                }
            }
        }
        catch (Exception e) {
            // Never let a poll failure kill the scheduled task; the next tick tries again.
            log.warn("Queue poll failed: {}", e.getMessage());
        }
    }
}
