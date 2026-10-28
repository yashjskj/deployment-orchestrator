package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.exception.JenkinsTokenException;
import ai.msg.deploymentorchestrator.helpers.JenkinsBuildService;
import ai.msg.deploymentorchestrator.helpers.JenkinsCredentialHelper;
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


/**
 * Triggers a Jenkins job with its build parameters and waits for the build to finish, as the user
 * the run is running as ({@link NodeExecutionContext#runAs()}).
 */
@RequiredArgsConstructor
@Component
public class JenkinsNodeExecutor implements NodeExecutor {

    private static final Logger log = LogManager.getLogger(JenkinsNodeExecutor.class);

    private final JenkinsBuildService jenkinsBuildService;

    private final ExecutionConfig executionConfig;

    private final JenkinsCredentialHelper jenkinsCredentialHelper;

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

        String request = "job: " + spec.getJobName() + "\nas: " + context.runAs()
                + "\nparameters:\n" + describe(resolved);

        Duration timeout = node.getTimeoutSeconds() > 0
                ? Duration.ofSeconds(node.getTimeoutSeconds())
                : Duration.ofMinutes(executionConfig.getJenkinsBuildTimeoutMinutes());

        Map<JSON_LOGGER_FIELDS, Object> logFields = new LinkedHashMap<>();
        logFields.put(JSON_LOGGER_FIELDS.executionId, context.executionId());
        logFields.put(JSON_LOGGER_FIELDS.nodeId, node.getId());
        logFields.put(JSON_LOGGER_FIELDS.nodeName, node.getName());

        BuildWithConsole outcome;
        try {
            // The console tail is read inside the same call, with the same credentials, because a
            // failed build's console is what explains it.
            outcome = jenkinsCredentialHelper.call(context.runAs(), credentials -> {
                JenkinsBuildService.BuildResult build = jenkinsBuildService.triggerAndWait(
                        spec.getJobName(), resolved, spec.isWaitForCompletion(), timeout, credentials, logFields);
                // Only pull the console log when it will actually be read: on failure. A passing
                // build's full console is noise and can be enormous.
                String console = !build.success() && build.buildNumber() >= 0
                        ? jenkinsBuildService.consoleTail(spec.getJobName(), build.buildNumber(),
                                executionConfig.getMaxResponseChars() / 2, credentials)
                        : null;
                return new BuildWithConsole(build, console);
            });
        }
        catch (JenkinsTokenException e) {
            // No build was triggered. The message names the user and what to fix, so the operator
            // can update the token and press Retry.
            log.warn("Jenkins node '{}' could not run as {}: {}", node.getName(), context.runAs(), e.getReason());
            return NodeOutcome.failed(request, null, e.getMessage(), null);
        }

        JenkinsBuildService.BuildResult result = outcome.build();
        String consoleTail = outcome.console();
        StringBuilder response = new StringBuilder(result.message());
        if (result.buildUrl() != null) response.append("\nbuild: ").append(result.buildUrl());

        if (consoleTail != null && !consoleTail.isBlank()) {
            response.append("\n\n--- console (tail) ---\n").append(consoleTail);
        }

        String responseText = Placeholders.truncate(response.toString(), executionConfig.getMaxResponseChars());
        return result.success()
                ? NodeOutcome.ok(request, responseText, result.buildUrl())
                : NodeOutcome.failed(request, responseText, result.message(), result.buildUrl());
    }

    private record BuildWithConsole(JenkinsBuildService.BuildResult build, String console) {
    }

    private String describe(Map<String, String> parameters) {
        if (parameters.isEmpty()) return "  (none — plain build)";
        StringBuilder out = new StringBuilder();
        parameters.forEach((key, value) -> out.append("  ").append(key).append(" = ").append(value).append('\n'));
        return out.toString();
    }
}
