package ai.msg.deploymentorchestrator.util;


/**
 * Context keys and module names for {@code JsonLogger} events, same shape as npm-service's
 * LoggerEnums. Fixed keys are what make the JSON lines queryable across runs: one spelling of
 * {@code executionId} everywhere, never {@code execId} in one place and {@code runId} in another.
 */
public class LoggerEnums {

    public enum JSON_LOGGER_FIELDS {
        module,
        event,
        executionId,
        flowName,
        flowVersion,
        runAttempt,
        stage,
        groupName,
        groupMode,
        nodeId,
        nodeName,
        nodeType,
        nodeStatus,
        attempt,
        maxAttempts,
        continueOnFailure,
        timeoutSeconds,
        durationMs,
        error,
        request,
        response,
        externalRef,
        executionStatus,
        jobName,
        parameters,
        waitForCompletion,
        queueUrl,
        buildNumber,
        buildUrl,
        buildResult,
        httpStatus,
        curlCommand,
        dbEngine,
        dbHost,
        dbName,
        query,
        readOnly
    }


    public enum MODULE_NAME {
        flow_engine,
        jenkins,
        queue_poller
    }
}
