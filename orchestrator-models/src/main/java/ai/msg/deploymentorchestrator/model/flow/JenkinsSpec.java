package ai.msg.deploymentorchestrator.model.flow;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;


/**
 * A Jenkins job to trigger. {@code parameters} holds the values the designer picked for the
 * job's build parameters — the parameter *definitions* themselves are always fetched live from
 * Jenkins (GET /api/jenkins/jobs/{job}/parameters) so a job gaining a parameter shows up in the
 * editor without a redeploy.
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
public class JenkinsSpec {

    private String jobName;

    /** Build parameter name -> value. Empty means "trigger a plain, parameterless build". */
    private Map<String, String> parameters = new LinkedHashMap<>();

    /** Wait for the build to finish (default) or fire-and-forget. */
    private boolean waitForCompletion = true;
}
