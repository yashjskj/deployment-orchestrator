package ai.msg.deploymentorchestrator.model.flow;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;


/** One of PRE_DEPLOYMENT / DEPLOYMENT / POST_DEPLOYMENT, holding its ordered groups. */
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
public class FlowStage {

    private StageType stage;

    private List<NodeGroup> groups = new ArrayList<>();
}
