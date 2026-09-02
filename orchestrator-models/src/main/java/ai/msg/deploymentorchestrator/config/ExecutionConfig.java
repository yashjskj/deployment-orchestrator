package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;


/**
 * Sizing and timeouts for the execution engine.
 *
 * As with the other config classes the bundled {@code application.properties} only supplies local
 * defaults; the central config service layers the deployed values above them at startup.
 */
@Getter
@Setter
@Configuration
public class ExecutionConfig implements Serializable {

    /** Concurrently running executions this instance will drive. */
    @Value("${orchestrator.execution.flow-pool-size:4}")
    private int flowPoolSize;

    /** Upper bound on nodes executing at once across all running executions. */
    @Value("${orchestrator.execution.node-pool-size:16}")
    private int nodePoolSize;

    @Value("${orchestrator.execution.jenkins-poll-interval-ms:3000}")
    private long jenkinsPollIntervalMs;

    @Value("${orchestrator.execution.jenkins-build-timeout-minutes:45}")
    private int jenkinsBuildTimeoutMinutes;

    @Value("${orchestrator.execution.curl-timeout-seconds:60}")
    private int curlTimeoutSeconds;

    @Value("${orchestrator.execution.db-query-timeout-seconds:60}")
    private int dbQueryTimeoutSeconds;

    /** Rows of a SELECT captured into the node response shown in the UI. */
    @Value("${orchestrator.execution.db-query-max-rows:200}")
    private int dbQueryMaxRows;

    /** Hard cap on a captured response body / console tail, in characters. */
    @Value("${orchestrator.execution.max-response-chars:20000}")
    private int maxResponseChars;

    /**
     * How often to sweep for APPROVED executions nobody has claimed.
     *
     * An approval starts its run directly, so this is a safety net rather than the main path: it
     * collects runs whose approving instance died before it could start them, and runs approved
     * against a replica that then went away.
     */
    @Value("${orchestrator.execution.queue-poll-interval-ms:5000}")
    private long queuePollIntervalMs;

    /** Executions older than this are deleted by the retention sweep. */
    @Value("${orchestrator.execution.history-retention-days:90}")
    private int historyRetentionDays;

    @Value("${orchestrator.execution.retention-sweep-interval-ms:3600000}")
    private long retentionSweepIntervalMs;
}
