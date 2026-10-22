package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.helpers.JenkinsBuildService;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;
import ai.msg.deploymentorchestrator.util.LoggerEnums.JSON_LOGGER_FIELDS;
import ai.msg.deploymentorchestrator.util.Placeholders;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;


/** Triggers a Jenkins job with its build parameters and waits for the build to finish. */
@RequiredArgsConstructor
@Component
public class JenkinsNodeExecutor implements NodeExecutor {

    private static final Logger log = LogManager.getLogger(JenkinsNodeExecutor.class);

    private final JenkinsBuildService jenkinsBuildService;

    private final ExecutionConfig executionConfig;

    @Override
    public NodeType supportedType() {
        return NodeType.JENKINS_JOB;
    }

    @Override
    public NodeOutcome execute(FlowNode node, NodeExecutionContext context) {
        JenkinsSpec spec = node.getJenkins();
        if (spec == null || spec.getJobName() == null || spec.getJobName().isBlank()) {
            return NodeOutcome.failed(null, null, "Node '" + node.getName() + "' has no Jenkins job configured", null);
        }

        Map<String, String> resolved = new LinkedHashMap<>();
        if (spec.getParameters() != null) {
            spec.getParameters().forEach((key, value) -> {
                String resolvedValue = Placeholders.resolve(value, context.metadata());
                // A parameter left blank in the designer is omitted so Jenkins applies its own
                // default, rather than being forced to an empty string.
                if (resolvedValue != null && !resolvedValue.isBlank()) resolved.put(key, resolvedValue);
            });
        }

        String request = "job: " + spec.getJobName() + "\nparameters:\n" + describe(resolved);

        Duration timeout = node.getTimeoutSeconds() > 0
                ? Duration.ofSeconds(node.getTimeoutSeconds())
                : Duration.ofMinutes(executionConfig.getJenkinsBuildTimeoutMinutes());

        Map<JSON_LOGGER_FIELDS, Object> logFields = new LinkedHashMap<>();
        logFields.put(JSON_LOGGER_FIELDS.executionId, context.executionId());
        logFields.put(JSON_LOGGER_FIELDS.nodeId, node.getId());
        logFields.put(JSON_LOGGER_FIELDS.nodeName, node.getName());

        JenkinsBuildService.BuildResult result = jenkinsBuildService.triggerAndWait(
                spec.getJobName(), resolved, spec.isWaitForCompletion(), timeout, logFields);

        StringBuilder response = new StringBuilder(result.message());
        if (result.buildUrl() != null) response.append("\nbuild: ").append(result.buildUrl());

        // Only pull the console log when it will actually be read: on failure, or when there is
        // nothing else to show. A passing build's full console is noise and can be enormous.
        if (!result.success() && result.buildNumber() >= 0) {
            String console = jenkinsBuildService.consoleTail(spec.getJobName(), result.buildNumber(),
                    executionConfig.getMaxResponseChars() / 2);
            if (console != null && !console.isBlank()) {
                response.append("\n\n--- console (tail) ---\n").append(console);
            }
        }

        String responseText = Placeholders.truncate(response.toString(), executionConfig.getMaxResponseChars());
        return result.success()
                ? NodeOutcome.ok(request, responseText, result.buildUrl())
                : NodeOutcome.failed(request, responseText, result.message(), result.buildUrl());
    }

    private String describe(Map<String, String> parameters) {
        if (parameters.isEmpty()) return "  (none — plain build)";
        StringBuilder out = new StringBuilder();
        parameters.forEach((key, value) -> out.append("  ").append(key).append(" = ").append(value).append('\n'));
        return out.toString();
    }
}
