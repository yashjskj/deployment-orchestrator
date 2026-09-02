package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.config.JenkinsConfig;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;


/**
 * Triggers Jenkins builds and follows them to a real result.
 *
 * The flow per build is the only reliable way to get from "POST accepted" to "this build number
 * passed", because Jenkins answers a trigger with a *queue item*, not a build:
 * <ol>
 *   <li>POST {job}/build or {job}/buildWithParameters (with a CSRF crumb when Jenkins wants one)</li>
 *   <li>follow the Location header to the queue item</li>
 *   <li>poll the queue item until it reports executable.number — the real build number</li>
 *   <li>poll that build until building=false, then read result</li>
 * </ol>
 */
@RequiredArgsConstructor
@Service
public class JenkinsBuildService {

    private static final Logger log = LogManager.getLogger(JenkinsBuildService.class);

    private final JenkinsConfig jenkinsConfig;

    private final ExecutionConfig executionConfig;

    private final RestTemplate restTemplate;

    private final JenkinsHelper jenkinsHelper;

    /** Outcome of a triggered build. {@code buildNumber} is -1 when it never got one. */
    public record BuildResult(boolean success, int buildNumber, String buildUrl, String result, String message) {
    }

    /**
     * Triggers a job and, when {@code waitForCompletion}, waits for its result.
     *
     * @param parameters build parameters; empty triggers a plain parameterless build
     */
    public BuildResult triggerAndWait(String jobName, Map<String, String> parameters, boolean waitForCompletion,
                                      Duration timeout) {
        String queueUrl = trigger(jobName, parameters);
        if (queueUrl == null) {
            return new BuildResult(false, -1, jobUrl(jobName), "NOT_TRIGGERED",
                    "Could not trigger '" + jobName + "' — Jenkins returned no queue location");
        }

        if (!waitForCompletion) {
            return new BuildResult(true, -1, queueUrl, "TRIGGERED",
                    "Triggered '" + jobName + "' without waiting (queued at " + queueUrl + ")");
        }

        int buildNumber = pollQueueForBuildNumber(queueUrl, timeout);
        if (buildNumber < 0) {
            return new BuildResult(false, -1, queueUrl, "QUEUE_TIMEOUT",
                    "'" + jobName + "' never left the Jenkins queue within " + timeout.toMinutes() + " minutes");
        }
        return pollBuildResult(jobName, buildNumber, timeout);
    }

    /** @return the queue item url, or null when the trigger failed */
    private String trigger(String jobName, Map<String, String> parameters) {
        HttpHeaders headers = jenkinsHelper.authHeaders();
        addCrumbIfPresent(headers);

        String base = jobUrl(jobName);
        String url;
        if (parameters != null && !parameters.isEmpty()) {
            // Spring Framework 7 removed UriComponentsBuilder.fromHttpUrl; fromUriString replaces it.
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(base + "/buildWithParameters");
            parameters.forEach(builder::queryParam);
            url = builder.encode().build().toUriString();
        }
        else {
            url = base + "/build";
        }

        try {
            ResponseEntity<Void> response =
                    restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(headers), Void.class);
            String location = response.getHeaders().getFirst("Location");
            if (location == null) {
                log.warn("Jenkins trigger for '{}' returned HTTP {} with no Location header",
                        jobName, response.getStatusCode());
            }
            return location;
        }
        catch (Exception e) {
            log.error("Failed to trigger Jenkins job '{}': {}", jobName, e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private void addCrumbIfPresent(HttpHeaders headers) {
        try {
            String url = jenkinsConfig.baseUrl() + "/crumbIssuer/api/json";
            ResponseEntity<Map> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(jenkinsHelper.authHeaders()), Map.class);
            Map<String, Object> body = response.getBody();
            if (body != null && body.get("crumb") != null && body.get("crumbRequestField") != null) {
                headers.set(String.valueOf(body.get("crumbRequestField")), String.valueOf(body.get("crumb")));
            }
        }
        catch (Exception e) {
            // Crumb issuer disabled or unreachable — normal for token-authenticated Jenkins.
            log.debug("No CSRF crumb available: {}", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private int pollQueueForBuildNumber(String queueUrl, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        String url = queueUrl.endsWith("/") ? queueUrl + "api/json" : queueUrl + "/api/json";

        while (Instant.now().isBefore(deadline)) {
            try {
                ResponseEntity<Map> response = restTemplate.exchange(
                        url, HttpMethod.GET, new HttpEntity<>(jenkinsHelper.authHeaders()), Map.class);
                Map<String, Object> body = response.getBody();
                if (body != null) {
                    if (Boolean.TRUE.equals(body.get("cancelled"))) return -1;
                    Map<String, Object> executable = (Map<String, Object>) body.get("executable");
                    if (executable != null && executable.get("number") != null) {
                        return ((Number) executable.get("number")).intValue();
                    }
                }
            }
            catch (Exception e) {
                log.debug("Queue poll {} failed, retrying: {}", url, e.getMessage());
            }
            if (!sleep(executionConfig.getJenkinsPollIntervalMs())) return -1;
        }
        return -1;
    }

    @SuppressWarnings("unchecked")
    private BuildResult pollBuildResult(String jobName, int buildNumber, Duration timeout) {
        String buildUrl = jobUrl(jobName) + "/" + buildNumber;
        String url = buildUrl + "/api/json";
        Instant deadline = Instant.now().plus(timeout);

        while (Instant.now().isBefore(deadline)) {
            try {
                ResponseEntity<Map> response = restTemplate.exchange(
                        url, HttpMethod.GET, new HttpEntity<>(jenkinsHelper.authHeaders()), Map.class);
                Map<String, Object> body = response.getBody();
                if (body != null && !Boolean.TRUE.equals(body.get("building"))) {
                    String result = String.valueOf(body.get("result"));
                    boolean success = "SUCCESS".equals(result);
                    return new BuildResult(success, buildNumber, buildUrl, result,
                            "Build #" + buildNumber + " finished: " + result);
                }
            }
            catch (Exception e) {
                log.debug("Build status poll {} failed, retrying: {}", url, e.getMessage());
            }
            if (!sleep(executionConfig.getJenkinsPollIntervalMs())) {
                return new BuildResult(false, buildNumber, buildUrl, "INTERRUPTED",
                        "Stopped waiting on build #" + buildNumber + " — execution was interrupted");
            }
        }
        return new BuildResult(false, buildNumber, buildUrl, "TIMEOUT",
                "Build #" + buildNumber + " did not finish within " + timeout.toMinutes() + " minutes");
    }

    /**
     * Tail of a build's console output, so a failed Jenkins node explains itself in the execution
     * view instead of only linking out to Jenkins.
     */
    public String consoleTail(String jobName, int buildNumber, int maxChars) {
        if (buildNumber < 0) return null;
        String url = jobUrl(jobName) + "/" + buildNumber + "/consoleText";
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(jenkinsHelper.authHeaders()), String.class);
            String text = response.getBody();
            if (text == null) return null;
            return text.length() <= maxChars ? text : text.substring(text.length() - maxChars);
        }
        catch (Exception e) {
            log.debug("Console fetch for {} #{} failed: {}", jobName, buildNumber, e.getMessage());
            return null;
        }
    }

    private String jobUrl(String jobName) {
        return jenkinsConfig.baseUrl() + "/job/" + JenkinsHelper.encodeJobPath(jobName);
    }

    /** @return false when the wait was interrupted, so the caller can abandon a cancelled run */
    private boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
