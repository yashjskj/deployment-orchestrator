package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.model.enums.ExecutionMode;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Checks and normalises a definition on save, so the execution engine can trust its input.
 *
 * Two things happen here that matter later: every node and group gets a stable id if the designer
 * did not supply one (node ids are the key for node_execution rows and therefore for retries), and
 * a DB_QUERY host is checked against the configured catalogue at *save* time rather than only at
 * run time — catching a typo while somebody is editing beats catching it halfway through a release.
 */
@RequiredArgsConstructor
@Service
public class FlowValidator {

    private final DbTargetService dbTargetService;

    /** Validates and normalises in place, then returns the same definition for chaining. */
    public FlowDefinition validateAndNormalize(FlowDefinition definition) {
        if (definition == null) throw new BadRequestException("A flow needs a definition");

        List<String> errors = new ArrayList<>();
        Set<String> seenNodeIds = new HashSet<>();
        Set<String> seenNodeNames = new HashSet<>();

        if (definition.getStages() == null) definition.setStages(new ArrayList<>());
        for (FlowStage stage : definition.getStages()) {
            if (stage.getStage() == null) {
                errors.add("A stage has no stage type");
                continue;
            }
            if (stage.getGroups() == null) stage.setGroups(new ArrayList<>());
            for (int g = 0; g < stage.getGroups().size(); g++) {
                NodeGroup group = stage.getGroups().get(g);
                normalizeGroup(group, stage.getStage(), g);
                for (FlowNode node : group.getNodes()) {
                    normalizeNode(node);
                    if (!seenNodeIds.add(node.getId())) {
                        errors.add("Duplicate node id '" + node.getId() + "'");
                    }
                    if (node.getName() != null && !seenNodeNames.add(node.getName().toLowerCase())) {
                        // A duplicate name is confusing in the log pane but not fatal, so it is
                        // reported as an error the designer can fix rather than silently renamed.
                        errors.add("Two nodes are both named '" + node.getName() + "'");
                    }
                    errors.addAll(validateNode(node, stage.getStage(), group.getName()));
                }
            }
        }

        if (definition.allNodes().isEmpty()) {
            errors.add("A flow needs at least one node");
        }
        if (!errors.isEmpty()) {
            throw new BadRequestException("This flow cannot be saved:\n- " + String.join("\n- ", errors));
        }
        return definition;
    }

    private void normalizeGroup(NodeGroup group, StageType stage, int index) {
        if (group.getId() == null || group.getId().isBlank()) group.setId(newId("grp"));
        if (group.getName() == null || group.getName().isBlank()) {
            group.setName("Step " + (index + 1));
        }
        if (group.getMode() == null) group.setMode(ExecutionMode.SEQUENTIAL);
        if (group.getNodes() == null) group.setNodes(new ArrayList<>());
    }

    private void normalizeNode(FlowNode node) {
        if (node.getId() == null || node.getId().isBlank()) node.setId(newId("node"));
        if (node.getName() == null || node.getName().isBlank()) {
            node.setName(node.getType() == null ? node.getId() : node.getType() + " " + node.getId());
        }
        if (node.getMaxRetries() < 0) node.setMaxRetries(0);
        if (node.getTimeoutSeconds() < 0) node.setTimeoutSeconds(0);
        if (node.getRollback() != null) normalizeNode(node.getRollback());
    }

    /**
     * Validates and normalises one node on its own, for repairing a failed node mid-release.
     *
     * Same rules as a full save — an operator fixing a node under pressure is exactly who should
     * not be allowed to point it at an unsanctioned database host or turn a curl step into a shell
     * command.
     */
    public void validateSingleNode(FlowNode node, StageType stage, String groupName) {
        if (node == null) throw new BadRequestException("No node supplied");
        normalizeNode(node);
        List<String> errors = validateNode(node, stage, groupName);
        if (!errors.isEmpty()) {
            throw new BadRequestException("This node cannot be saved:\n- " + String.join("\n- ", errors));
        }
    }

    private List<String> validateNode(FlowNode node, StageType stage, String groupName) {
        List<String> errors = new ArrayList<>();
        String where = "'" + node.getName() + "' (" + stage + " / " + groupName + ")";

        if (node.getType() == null) {
            errors.add("Node " + where + " has no type");
            return errors;
        }

        switch (node.getType()) {
            case JENKINS_JOB -> {
                if (node.getJenkins() == null || isBlank(node.getJenkins().getJobName())) {
                    errors.add("Jenkins node " + where + " has no job selected");
                }
            }
            case CURL -> {
                if (node.getCurl() == null || isBlank(node.getCurl().getCommand())) {
                    errors.add("Curl node " + where + " has no command");
                }
                else if (!node.getCurl().getCommand().trim().startsWith("curl")) {
                    errors.add("Curl node " + where + " must start with 'curl'");
                }
            }
            case DB_QUERY -> {
                if (node.getDbQuery() == null) {
                    errors.add("Query node " + where + " is not configured");
                    break;
                }
                if (node.getDbQuery().getEngine() == null) {
                    errors.add("Query node " + where + " has no engine selected");
                }
                if (isBlank(node.getDbQuery().getHost())) {
                    errors.add("Query node " + where + " has no host selected");
                }
                else if (node.getDbQuery().getEngine() != null
                        && !dbTargetService.isKnownHost(node.getDbQuery().getEngine(), node.getDbQuery().getHost())) {
                    errors.add("Query node " + where + " points at '" + node.getDbQuery().getHost()
                            + "', which is not a configured host for " + node.getDbQuery().getEngine());
                }
                if (isBlank(node.getDbQuery().getQuery())) {
                    errors.add("Query node " + where + " has no query");
                }
            }
            case MANUAL_GATE -> {
                // Nothing to configure — its whole behaviour is "stop here until a release
                // manager resumes", so an empty spec is correct.
            }
        }

        if (node.getRollback() != null) {
            if (node.getRollback().getType() == NodeType.MANUAL_GATE) {
                errors.add("Node " + where + " has a manual gate as its rollback action, which would "
                        + "stall the rollback it is supposed to perform");
            }
            else {
                errors.addAll(validateNode(node.getRollback(), stage, groupName));
            }
        }
        return errors;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String newId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
