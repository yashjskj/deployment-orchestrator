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
 * source that sits *above* the bundled file (see start.sh for the system properties it reads). So
 * the Jenkins token never needs to be committed.
 */
@Getter
@Setter
@Configuration
public class JenkinsConfig implements Serializable {

    @Value("${orchestrator.jenkins.url:https://jenkins.internal.netomi.com}")
    private String jenkinsUrl;

    @Value("${orchestrator.jenkins.user:}")
    private String jenkinsUser;

    @Value("${orchestrator.jenkins.token:}")
    private String jenkinsToken;

    /**
     * Only jobs whose name matches are offered in the designer. The default keeps every job;
     * narrow it (e.g. {@code .*-deploy-pipeline-kubernetes}) to declutter a busy Jenkins.
     */
    @Value("${orchestrator.jenkins.job-filter-regex:.*}")
    private String jenkinsJobFilterRegex;

    public boolean hasAuth() {
        return jenkinsUser != null && !jenkinsUser.isBlank() && jenkinsToken != null && !jenkinsToken.isBlank();
    }

    public String baseUrl() {
        return jenkinsUrl == null ? "" : jenkinsUrl.replaceAll("/+$", "");
    }
}
