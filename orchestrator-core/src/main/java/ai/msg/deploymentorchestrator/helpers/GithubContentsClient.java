package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.GithubConfig;
import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


/**
 * Lists file names in a GitHub folder — the same thing Jenkins' Scriptler scripts such as
 * loadConfigManagerServiceNamesFromGithub.groovy do to build a parameter's choices.
 *
 * Deliberately its own JDK client rather than the shared RestTemplate: that one trusts every
 * certificate for the self-signed internal Jenkins, and a GitHub token must not travel over it.
 *
 * Results are cached briefly because the designer re-asks on every upstream change, and GitHub
 * rate-limits the contents api; a new service file shows up within {@link #TTL}.
 */
@Component
public class GithubContentsClient {

    static final Duration TTL = Duration.ofMinutes(5);

    private final GithubConfig githubConfig;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(List<String> names, Instant expires) {
    }

    public GithubContentsClient(GithubConfig githubConfig) {
        this.githubConfig = githubConfig;
    }

    public boolean configured() {
        return githubConfig.hasToken();
    }

    /**
     * Names of the files (not sub-folders) directly in {@code path} of {@code repo}, with their
     * extension dropped, in GitHub's order.
     *
     * @param repo "owner/name"
     * @throws IllegalStateException with an operator-readable reason when GitHub cannot be read
     */
    public List<String> fileNames(String repo, String path) {
        String key = repo + ":" + path;
        Cached cached = cache.get(key);
        if (cached != null && cached.expires().isAfter(Instant.now())) return cached.names();

        List<String> names = fetch(repo, path);
        cache.put(key, new Cached(names, Instant.now().plus(TTL)));
        return names;
    }

    private List<String> fetch(String repo, String path) {
        if (!configured()) throw new IllegalStateException("no GitHub token is configured (orchestrator.github.token)");
        String url = githubConfig.apiBaseUrl() + "/repos/" + repo + "/contents/"
                + UriUtils.encodePath(path.replaceAll("^/+", ""), StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + githubConfig.getGithubToken())
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "deployment-orchestrator")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while reading GitHub");
        }
        catch (Exception e) {
            throw new IllegalStateException("GitHub is unreachable: " + e.getMessage());
        }
        if (response.statusCode() == 404) return List.of();
        if (response.statusCode() != 200) {
            throw new IllegalStateException("GitHub answered HTTP " + response.statusCode() + " for " + repo + "/" + path);
        }
        return parseFileNames(response.body());
    }

    static List<String> parseFileNames(String body) {
        List<String> names = new ArrayList<>();
        try {
            JsonNode entries = ObjectMapperConfig.internalMapper().readTree(body);
            for (JsonNode entry : entries) {
                if (!"file".equals(entry.path("type").asText())) continue;
                String name = entry.path("name").asText("");
                int dot = name.lastIndexOf('.');
                names.add(dot > 0 ? name.substring(0, dot) : name);
            }
        }
        catch (Exception e) {
            throw new IllegalStateException("GitHub returned a listing that could not be read");
        }
        return names;
    }
}
