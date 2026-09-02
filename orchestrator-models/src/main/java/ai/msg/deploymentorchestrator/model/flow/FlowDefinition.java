package ai.msg.deploymentorchestrator.model.flow;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;


/**
 * The editable shape of a release flow, stored as a JSON column on {@code release_flow} and
 * snapshotted onto every execution so that editing a flow never rewrites the history of a run
 * that already happened.
 *
 * {@code @JsonIgnoreProperties(ignoreUnknown = true)} matters here: definitions written by an
 * older or newer version of the designer must still deserialize.
 */
/*
 * Deliberately no @AllArgsConstructor on the flow models.
 *
 * Spring Boot 4 configures Jackson with properties-based constructor detection, so a single
 * argument-taking constructor is treated as the creator. With one present, a JSON object that
 * omits a field gets the JVM default for it instead of the field initializer — which silently
 * turned `enabled`, `waitForCompletion` and `failOnHttpError` to false on every definition that
 * did not spell them out. Leaving the no-args constructor as the only one forces setter binding,
 * so the initializers below are the real defaults.
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FlowDefinition {

    private List<FlowStage> stages = new ArrayList<>();

    /** Free-form key/value pairs surfaced in the execution header (ticket id, release name, ...). */
    private Map<String, String> metadata = new LinkedHashMap<>();

    /** Notifications for this flow; optional. */
    private String slackWebhookUrl;

    /** Stages in execution order, filling in any stage the definition omitted. */
    @JsonIgnore
    public List<FlowStage> orderedStages() {
        List<FlowStage> ordered = new ArrayList<>();
        for (StageType type : StageType.values()) {
            ordered.add(stage(type).orElseGet(() -> {
                FlowStage placeholder = new FlowStage();
                placeholder.setStage(type);
                return placeholder;
            }));
        }
        return ordered;
    }

    @JsonIgnore
    public Optional<FlowStage> stage(StageType type) {
        return stages == null ? Optional.empty()
                : stages.stream().filter(s -> s.getStage() == type).findFirst();
    }

    /** Every node across every stage and group, in execution order. */
    @JsonIgnore
    public List<FlowNode> allNodes() {
        List<FlowNode> all = new ArrayList<>();
        for (FlowStage stage : orderedStages()) {
            if (stage.getGroups() == null) continue;
            for (NodeGroup group : stage.getGroups()) {
                if (group.getNodes() != null) all.addAll(group.getNodes());
            }
        }
        return all;
    }
}
