package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;


/**
 * Read-only GitHub access, used to list the folders some Jenkins Active Choices parameters build
 * their choices from (e.g. config-update's ServiceName). Like the Jenkins token, the token comes
 * from the config service in deployed environments and is never committed.
 */
@Getter
@Setter
@Configuration
public class GithubConfig implements Serializable {

    @Value("${orchestrator.github.api-url:https://api.github.com}")
    private String githubApiUrl;

    /** Needs only read access to repository contents. */
    @Value("${orchestrator.github.token:}")
    private String githubToken;

    public boolean hasToken() {
        return githubToken != null && !githubToken.isBlank();
    }

    public String apiBaseUrl() {
        return githubApiUrl == null ? "" : githubApiUrl.replaceAll("/+$", "");
    }
}
