package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.enums.ExecutionStatus;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.FlowExecutionEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.FlowExecutionRepository;
import ai.msg.deploymentorchestrator.util.JsonEvent;
import ai.msg.deploymentorchestrator.util.LoggerEnums.JSON_LOGGER_FIELDS;
import ai.msg.deploymentorchestrator.util.LoggerEnums.MODULE_NAME;
import lombok.RequiredArgsConstructor;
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
                    JsonEvent.of(MODULE_NAME.queue_poller, "execution_picked_up")
                            .field(JSON_LOGGER_FIELDS.executionId, execution.getId())
                            .field(JSON_LOGGER_FIELDS.flowName, execution.getFlowName())
                            .info("Picked up approved execution");
                }
            }
        }
        catch (Exception e) {
            // Never let a poll failure kill the scheduled task; the next tick tries again.
            JsonEvent.of(MODULE_NAME.queue_poller, "queue_poll_failed")
                    .field(JSON_LOGGER_FIELDS.error, e.getMessage())
                    .exception(e)
                    .warn("Queue poll failed");
        }
    }
}
