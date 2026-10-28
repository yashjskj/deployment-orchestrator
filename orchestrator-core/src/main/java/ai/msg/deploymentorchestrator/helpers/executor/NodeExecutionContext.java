package ai.msg.deploymentorchestrator.helpers.executor;

import java.util.Map;


/**
 * What an executor knows about the run it is part of.
 *
 * @param executionId the run this node belongs to
 * @param metadata    values available to {@code ${...}} placeholders in the node's spec
 * @param runAs       email of the user whose Jenkins token the run's Jenkins nodes use
 */
public record NodeExecutionContext(String executionId, Map<String, String> metadata, String runAs) {
}
