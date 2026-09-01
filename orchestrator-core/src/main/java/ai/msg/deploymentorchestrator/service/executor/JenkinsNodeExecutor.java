package ai.msg.deploymentorchestrator.service.executor;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;
import ai.msg.deploymentorchestrator.service.JenkinsBuildService;
import ai.msg.deploymentorchestrator.util.Placeholders;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Triggers a Jenkins job with its build parameters and waits for the build to finish. */
@Slf4j
@RequiredArgsConstructor
@Component
public class JenkinsNodeExecutor implements NodeExecutor {

    private final JenkinsBuildService jenkinsBuildService;

    private final OrchestratorProperties props;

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
                : Duration.ofMinutes(props.getExecution().getJenkinsBuildTimeoutMinutes());

        JenkinsBuildService.BuildResult result =
                jenkinsBuildService.triggerAndWait(spec.getJobName(), resolved, spec.isWaitForCompletion(), timeout);

        StringBuilder response = new StringBuilder(result.message());
        if (result.buildUrl() != null) response.append("\nbuild: ").append(result.buildUrl());

        // Only pull the console log when it will actually be read: on failure, or when there is
        // nothing else to show. A passing build's full console is noise and can be enormous.
        if (!result.success() && result.buildNumber() >= 0) {
            String console = jenkinsBuildService.consoleTail(spec.getJobName(), result.buildNumber(),
                    props.getExecution().getMaxResponseChars() / 2);
            if (console != null && !console.isBlank()) {
                response.append("\n\n--- console (tail) ---\n").append(console);
            }
        }

        String responseText = Placeholders.truncate(response.toString(), props.getExecution().getMaxResponseChars());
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
