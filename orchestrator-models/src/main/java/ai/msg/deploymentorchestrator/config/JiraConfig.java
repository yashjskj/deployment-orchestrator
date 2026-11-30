package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;

@Getter
@Setter
@Configuration
public class JiraConfig implements Serializable {

    @Value("${orchestrator.jira.base-url:}")
    private String jiraUrl;

    @Value("${orchestrator.jira.email:}")
    private String email;

    @Value("${orchestrator.jira.api-token:}")
    private String apiToken;

    @Value("${orchestrator.jira.deployment-steps-field:customfield_11071}")
    private String deploymentStepsField;

    public String baseUrl() {
        return jiraUrl == null ? "" : jiraUrl.replaceAll("/+$", "");
    }

    public boolean configured() {
        return !baseUrl().isBlank() && email != null && !email.isBlank()
                && apiToken != null && !apiToken.isBlank();
    }
}
