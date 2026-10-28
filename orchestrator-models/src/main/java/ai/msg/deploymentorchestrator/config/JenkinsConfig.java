package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;


/**
 * Jenkins connection details.
 *
 * Values come from the bundled {@code application.properties} and are then overridden by whatever
 * the central config service returns — msgai-config-client installs its payload as a property
 * source that sits *above* the bundled file (see start.sh for the system properties it reads).
 *
 * There is deliberately no service credential here. Every Jenkins call is made as the signed-in
 * user, with their own API token (username = their sign-in email), so Jenkins' own permissions
 * and audit trail apply to each person — see JenkinsCredentialHelper.
 */
@Getter
@Setter
@Configuration
public class JenkinsConfig implements Serializable {

    @Value("${orchestrator.jenkins.url:https://jenkins.internal.netomi.com}")
    private String jenkinsUrl;

    /**
     * Only jobs whose name matches are offered in the designer. The default keeps every job;
     * narrow it (e.g. {@code .*-deploy-pipeline-kubernetes}) to declutter a busy Jenkins.
     */
    @Value("${orchestrator.jenkins.job-filter-regex:.*}")
    private String jenkinsJobFilterRegex;

    public String baseUrl() {
        return jenkinsUrl == null ? "" : jenkinsUrl.replaceAll("/+$", "");
    }
}
