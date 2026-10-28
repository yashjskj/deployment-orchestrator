package ai.msg.deploymentorchestrator.util;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.CurlSpec;
import ai.msg.deploymentorchestrator.model.flow.DbQuerySpec;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;

import java.util.List;
import java.util.Locale;
import java.util.Map;


/**
 * Prompts for naming designer nodes and groups with the LLM gateway, and clean-up of what comes
 * back. Pure functions, so the part that decides what leaves the building is easy to test.
 *
 * Everything sent is masked first: curl commands and Jenkins parameters routinely carry tokens and
 * passwords, and a name is never worth leaking one to a third-party model.
 */
public final class StepNaming {

    public static final int MAX_NAME_CHARS = 60;

    /** Enough of a query or command to tell what it does, not enough to ship a script. */
    private static final int MAX_DETAIL_CHARS = 1500;

    /**
     * Written against real flows: without the rules below the model re-cased identifiers
     * ("Npm-Rest"), repeated the flow-wide environment in every name, and expanded abbreviations the
     * team uses ("Performance Metrics Service" for NPM). The examples carry most of the weight.
     */
    public static final String NODE_INSTRUCTIONS = """
            You name one step of a release flow in Netomi's deployment orchestrator. Release \
            managers scan these names in a long list, so they must be short, specific and consistent.

            Reply with the name only: "<Verb> <target>", 2 to 5 words, at most 40 characters, no \
            quotes, no trailing punctuation.
            - Start with a verb that says what the step does: Deploy, Update, Apply, Run, Migrate, \
            Enable, Disable, Verify, Check, Notify, Approve, Restart, Scale.
            - The target is the thing that changes or is checked: a service, config, secret, flag, \
            table or endpoint.
            - Keep identifiers exactly as they appear in the input (npm-kafka, qa-devops-configs, \
            new_checkout) — never re-case or expand them. Prefer an abbreviation the flow's existing \
            names already use.
            - Leave out the environment, region and cluster when they match the flow's — every step \
            shares them. Mention one only when this step differs.
            - Leave out words that say nothing about this step: Jenkins, Job, Pipeline, Kubernetes, \
            Step, Execution.
            - When steps differ only by a parameter (e.g. which service), the name must show that \
            difference.
            - If other steps are already named, match their style and vocabulary.
            - Never include secrets.

            Examples:
            config-update, ServiceName=npm-kafka, Environment=qa (flow env qa) -> Update npm-kafka Config
            config-update, ServiceName=npm-rest, Environment=prod (flow env qa) -> Update npm-rest Config in prod
            netomi-performance-metrics-java-deploy-pipeline-kubernetes, build ${NPM_BUILD}, flow names use "NPM" -> Deploy NPM
            UPDATE feature_flag SET enabled = 1 WHERE name = 'new_checkout' -> Enable new_checkout Flag
            SELECT COUNT(*) FROM orders WHERE status = 'FAILED' (read-only) -> Check Failed Orders
            curl https://orders.internal/health, expects "UP" -> Verify Orders Health
            curl -X POST https://hooks.slack.com/... -> Notify Slack
            Manual gate, post-deployment -> Approve Post-Deploy Checks""";

    public static final String GROUP_INSTRUCTIONS = """
            You name a group of steps in a release flow in Netomi's deployment orchestrator. A \
            group's steps run together, in parallel or one after another, and release managers scan \
            group names to see what each phase of the release does.

            Reply with the name only: 2 to 4 words, at most 32 characters, no quotes, no trailing \
            punctuation.
            - Say what the group achieves as a whole — never list its steps.
            - Keep identifiers exactly as written; prefer an abbreviation the flow already uses.
            - Leave out the environment and words that say nothing: Jenkins, Job, Step, Group, \
            Execution.
            - If other groups are already named, match their style and vocabulary.

            Examples:
            Update npm-kafka Config; Update npm-rest Config -> Update NPM Configs
            Deploy NPM; Deploy npm-rest -> Deploy NPM Services
            Verify Orders Health; Check Failed Orders -> Post-Deploy Checks
            Approve Post-Deploy Checks -> Release Sign-off
            Enable new_checkout Flag -> Enable new_checkout""";

    /** Other names sent as style examples; a flow with more than this says nothing new. */
    private static final int MAX_OTHER_NAMES = 25;

    /**
     * What the flow around a node or group looks like.
     *
     * @param metadataKeys run placeholder keys (e.g. NPM_BUILD), which often name a service
     * @param otherNames   names already in the flow, for matching style and abbreviations
     */
    public record FlowContext(String flowName, String environment, List<String> metadataKeys,
                              List<String> otherNames) {
    }

    private StepNaming() {
    }

    public static String describeNode(FlowNode node, StageType stage, String groupName, FlowContext context) {
        StringBuilder out = new StringBuilder();
        appendContext(out, context, "steps");
        if (stage != null) out.append("Stage: ").append(stageLabel(stage)).append('\n');
        if (groupName != null && !groupName.isBlank() && !isPlaceholderGroupName(groupName)) {
            out.append("Group: ").append(groupName.trim()).append('\n');
        }
        appendNodeDetail(out, node, "");
        return out.toString();
    }

    public static String describeGroup(List<FlowNode> nodes, StageType stage, boolean parallel, FlowContext context) {
        StringBuilder out = new StringBuilder();
        appendContext(out, context, "groups");
        if (stage != null) out.append("Stage: ").append(stageLabel(stage)).append('\n');
        out.append("Steps run ").append(parallel ? "in parallel" : "one after another").append(":\n");
        int index = 1;
        for (FlowNode node : nodes) {
            out.append(index++).append(". ");
            if (node.getName() != null && !node.getName().isBlank()) out.append(node.getName().trim()).append(" — ");
            out.append(typeLabel(node)).append(summary(node)).append('\n');
        }
        return out.toString();
    }

    private static void appendContext(StringBuilder out, FlowContext context, String otherWhat) {
        if (context == null) return;
        if (notBlank(context.flowName())) out.append("Flow: ").append(clip(context.flowName(), 120)).append('\n');
        if (notBlank(context.environment())) out.append("Flow environment: ").append(context.environment().trim()).append('\n');
        if (context.metadataKeys() != null && !context.metadataKeys().isEmpty()) {
            out.append("Run metadata keys: ").append(joined(context.metadataKeys())).append('\n');
        }
        if (context.otherNames() != null && !context.otherNames().isEmpty()) {
            out.append("Other ").append(otherWhat).append(" in this flow: ").append(joined(context.otherNames())).append('\n');
        }
    }

    private static String joined(List<String> values) {
        return values.stream()
                .filter(StepNaming::notBlank)
                .map(value -> clip(value, 60))
                .distinct()
                .limit(MAX_OTHER_NAMES)
                .reduce((left, right) -> left + ", " + right)
                .orElse("");
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** "Step 3" is what a new group is called before anyone names it — not a real name. */
    public static boolean isPlaceholderGroupName(String name) {
        return name == null || name.isBlank() || name.trim().matches("(?i)step \\d+");
    }

    /**
     * The first usable line of the model's answer, stripped of the quoting and punctuation models
     * add despite being told not to, and capped at a word boundary.
     *
     * @return null when nothing usable is left
     */
    public static String sanitize(String raw) {
        if (raw == null) return null;
        String line = raw.lines().map(String::trim).filter(candidate -> !candidate.isEmpty()).findFirst().orElse("");
        line = line.replaceFirst("(?i)^(name|title|step name|group name)\\s*:\\s*", "");
        line = line.replaceAll("^[\\s\"'`*#>\\-•]+|[\\s\"'`*]+$", "");
        line = line.replaceAll("[.!:;,]+$", "");
        line = line.replaceAll("\\s+", " ").trim();
        if (line.length() > MAX_NAME_CHARS) {
            int cut = line.lastIndexOf(' ', MAX_NAME_CHARS);
            line = line.substring(0, cut > 20 ? cut : MAX_NAME_CHARS).trim();
        }
        return line.isEmpty() ? null : line;
    }

    private static void appendNodeDetail(StringBuilder out, FlowNode node, String indent) {
        out.append(indent).append("Type: ").append(typeLabel(node)).append('\n');
        if (node.getType() == null) return;
        switch (node.getType()) {
            case JENKINS_JOB -> {
                JenkinsSpec jenkins = node.getJenkins();
                if (jenkins == null) return;
                out.append(indent).append("Job: ").append(jenkins.getJobName()).append('\n');
                Map<String, Object> parameters = jenkins.getParameters() == null ? Map.of()
                        : SecretMasker.maskParameters(jenkins.getParameters());
                if (parameters != null && !parameters.isEmpty()) {
                    out.append(indent).append("Parameters:\n");
                    parameters.forEach((key, value) -> {
                        if (value != null && !String.valueOf(value).isBlank()) {
                            out.append(indent).append("  ").append(key).append(" = ")
                                    .append(clip(String.valueOf(value), 200)).append('\n');
                        }
                    });
                }
            }
            case CURL -> {
                CurlSpec curl = node.getCurl();
                if (curl == null) return;
                out.append(indent).append("Command:\n").append(clip(SecretMasker.maskText(curl.getCommand()), MAX_DETAIL_CHARS)).append('\n');
                if (curl.getExpectedResponseContains() != null && !curl.getExpectedResponseContains().isBlank()) {
                    out.append(indent).append("Expects the response to contain: ")
                            .append(clip(curl.getExpectedResponseContains(), 200)).append('\n');
                }
            }
            case DB_QUERY -> {
                DbQuerySpec query = node.getDbQuery();
                if (query == null) return;
                out.append(indent).append("Engine: ").append(query.getEngine()).append('\n');
                if (query.getDatabase() != null && !query.getDatabase().isBlank()) {
                    out.append(indent).append("Database: ").append(query.getDatabase()).append('\n');
                }
                if (query.isReadOnly()) out.append(indent).append("Read-only (a verification query)\n");
                out.append(indent).append("SQL:\n").append(clip(SecretMasker.maskText(query.getQuery()), MAX_DETAIL_CHARS)).append('\n');
            }
            case MANUAL_GATE -> out.append(indent).append("Holds the release until a release manager resumes it\n");
        }
    }

    /** One line per node for a group prompt — the node's name usually says enough already. */
    private static String summary(FlowNode node) {
        if (node.getType() == null) return "";
        return switch (node.getType()) {
            case JENKINS_JOB -> node.getJenkins() == null ? "" : " (job " + node.getJenkins().getJobName() + ")";
            case DB_QUERY -> node.getDbQuery() == null ? ""
                    : " (" + clip(SecretMasker.maskText(node.getDbQuery().getQuery()), 120).replace('\n', ' ') + ")";
            case CURL -> node.getCurl() == null ? ""
                    : " (" + clip(SecretMasker.maskText(node.getCurl().getCommand()), 120).replace('\n', ' ') + ")";
            case MANUAL_GATE -> "";
        };
    }

    private static String typeLabel(FlowNode node) {
        if (node.getType() == null) return "Unknown";
        return switch (node.getType()) {
            case JENKINS_JOB -> "Jenkins job";
            case DB_QUERY -> "Database query";
            case CURL -> "HTTP call (curl)";
            case MANUAL_GATE -> "Manual approval gate";
        };
    }

    private static String stageLabel(StageType stage) {
        String words = stage.name().toLowerCase(Locale.ROOT).replace('_', '-');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static String clip(String value, int max) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + " …";
    }
}
