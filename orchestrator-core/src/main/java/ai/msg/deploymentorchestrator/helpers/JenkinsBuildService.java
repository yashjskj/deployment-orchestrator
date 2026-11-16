package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.config.JenkinsConfig;
import ai.msg.deploymentorchestrator.util.JsonEvent;
import ai.msg.deploymentorchestrator.util.LoggerEnums.JSON_LOGGER_FIELDS;
import ai.msg.deploymentorchestrator.util.LoggerEnums.MODULE_NAME;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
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
 *
 * Every request carries the credentials of the user the run is running as, so the build shows up
 * in Jenkins as started by that person.
 */
@RequiredArgsConstructor
@Service
public class JenkinsBuildService {

    private static final Logger log = LogManager.getLogger(JenkinsBuildService.class);

    private final JenkinsConfig jenkinsConfig;

    private final ExecutionConfig executionConfig;

    private final RestTemplate restTemplate;

    /** Outcome of a triggered build. {@code buildNumber} is -1 when it never got one. */
    public record BuildResult(boolean success, int buildNumber, String buildUrl, String result, String message) {
    }

    /** Queue location on success, otherwise why the trigger failed. */
    private record TriggerResult(String queueUrl, String error) {
    }

    /**
     * Triggers a job and, when {@code waitForCompletion}, waits for its result.
     *
     * @param parameters  build parameters; empty triggers a plain parameterless build
     * @param credentials who the build is triggered as
     * @param logFields   the execution/node this build belongs to, stamped on every log event
     * @throws ai.msg.deploymentorchestrator.exception.JenkinsTokenException when Jenkins rejects
     *         the credentials at trigger time
     */
    public BuildResult triggerAndWait(String jobName, Map<String, String> parameters, boolean waitForCompletion,
                                      Duration timeout, JenkinsCredentials credentials,
                                      Map<JSON_LOGGER_FIELDS, Object> logFields) {
        Instant start = Instant.now();
        TriggerResult triggered = trigger(jobName, parameters, credentials, logFields);
        if (triggered.queueUrl() == null) {
            return new BuildResult(false, -1, jobUrl(jobName), "NOT_TRIGGERED",
                    "Could not trigger '" + jobName + "': " + triggered.error());
        }
        String queueUrl = triggered.queueUrl();

        if (!waitForCompletion) {
            return new BuildResult(true, -1, queueUrl, "TRIGGERED",
                    "Triggered '" + jobName + "' without waiting (queued at " + queueUrl + ")");
        }

        int buildNumber = pollQueueForBuildNumber(queueUrl, timeout, credentials);
        if (buildNumber < 0) {
            event("jenkins_queue_timeout", jobName, logFields)
                    .field(JSON_LOGGER_FIELDS.queueUrl, queueUrl)
                    .field(JSON_LOGGER_FIELDS.durationMs, Duration.between(start, Instant.now()).toMillis())
                    .error("Build never left the Jenkins queue (timed out or cancelled)");
            return new BuildResult(false, -1, queueUrl, "QUEUE_TIMEOUT",
                    "'" + jobName + "' never left the Jenkins queue within " + timeout.toMinutes() + " minutes");
        }
        event("jenkins_build_started", jobName, logFields)
                .field(JSON_LOGGER_FIELDS.queueUrl, queueUrl)
                .field(JSON_LOGGER_FIELDS.buildNumber, buildNumber)
                .field(JSON_LOGGER_FIELDS.buildUrl, jobUrl(jobName) + "/" + buildNumber)
                .field(JSON_LOGGER_FIELDS.durationMs, Duration.between(start, Instant.now()).toMillis())
                .info("Jenkins build left the queue");

        BuildResult result = pollBuildResult(jobName, buildNumber, timeout, credentials);
        JsonEvent finished = event("jenkins_build_finished", jobName, logFields)
                .field(JSON_LOGGER_FIELDS.buildNumber, result.buildNumber())
                .field(JSON_LOGGER_FIELDS.buildUrl, result.buildUrl())
                .field(JSON_LOGGER_FIELDS.buildResult, result.result())
                .field(JSON_LOGGER_FIELDS.durationMs, Duration.between(start, Instant.now()).toMillis());
        if (result.success()) finished.info("Jenkins build finished: " + result.result());
        else finished.error("Jenkins build finished: " + result.result());
        return result;
    }

    private TriggerResult trigger(String jobName, Map<String, String> parameters, JenkinsCredentials credentials,
                                  Map<JSON_LOGGER_FIELDS, Object> logFields) {
        HttpHeaders headers = credentials.authHeaders();
        addCrumbIfPresent(headers, credentials);

        URI url = triggerUri(jobUrl(jobName), parameters);
        try {
            ResponseEntity<Void> response;
            try {
                response = restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(headers), Void.class);
            }
            catch (RestClientResponseException e) {
                if (!isParameterizedJobRejectingPlainBuild(url, e)) throw e;
                // Every parameter was left blank (so all were omitted), but the job is
                // parameterized: Jenkins refuses a bare /build with 400 "Nothing is submitted".
                // /buildWithParameters with no query starts it with the job's own defaults.
                event("jenkins_trigger_retry", jobName, logFields)
                        .info("Job is parameterized; retrying with buildWithParameters and Jenkins defaults");
                response = restTemplate.exchange(URI.create(jobUrl(jobName) + "/buildWithParameters"),
                        HttpMethod.POST, new HttpEntity<>(headers), Void.class);
            }
            String location = response.getHeaders().getFirst("Location");
            if (location == null) {
                String error = "Jenkins returned HTTP " + response.getStatusCode().value() + " with no queue location";
                event("jenkins_trigger_failed", jobName, logFields)
                        .field(JSON_LOGGER_FIELDS.parameters, parameters)
                        .field(JSON_LOGGER_FIELDS.httpStatus, response.getStatusCode().value())
                        .field(JSON_LOGGER_FIELDS.error, error)
                        .warn("Jenkins trigger returned no Location header");
                return new TriggerResult(null, error);
            }
            event("jenkins_triggered", jobName, logFields)
                    .field(JSON_LOGGER_FIELDS.parameters, parameters)
                    .field(JSON_LOGGER_FIELDS.queueUrl, location)
                    .info("Jenkins job triggered");
            return new TriggerResult(location, null);
        }
        catch (RestClientResponseException e) {
            if (JenkinsCredentials.isRejection(e)) {
                event("jenkins_trigger_failed", jobName, logFields)
                        .field(JSON_LOGGER_FIELDS.httpStatus, 401)
                        .field(JSON_LOGGER_FIELDS.error, "Jenkins rejected the token for " + credentials.username())
                        .warn("Jenkins rejected the user's API token");
                throw credentials.rejected();
            }
            // Jenkins explains a rejected trigger (unknown parameter, missing permission) in the
            // body; without it the log only says "400".
            String error = "HTTP " + e.getStatusCode().value() + " " + e.getResponseBodyAsString();
            event("jenkins_trigger_failed", jobName, logFields)
                    .field(JSON_LOGGER_FIELDS.parameters, parameters)
                    .field(JSON_LOGGER_FIELDS.httpStatus, e.getStatusCode().value())
                    .field(JSON_LOGGER_FIELDS.error, error)
                    .exception(e)
                    .error("Failed to trigger Jenkins job");
            return new TriggerResult(null, error);
        }
        catch (Exception e) {
            event("jenkins_trigger_failed", jobName, logFields)
                    .field(JSON_LOGGER_FIELDS.parameters, parameters)
                    .field(JSON_LOGGER_FIELDS.error, e.getMessage())
                    .exception(e)
                    .error("Failed to trigger Jenkins job");
            return new TriggerResult(null, e.getMessage());
        }
    }

    /**
     * The trigger URL, as a {@link URI} so RestTemplate does not treat it as a URI template.
     *
     * Passing a String here was the {@code {"test":1}} bug: RestTemplate expands {@code {...}} in
     * a String url as template variables, so any JSON parameter value failed with "Not enough
     * variable values available to expand". Values are encoded strictly (everything outside the
     * unreserved set) because the lenient query encoding leaves {@code +} and {@code &} alone,
     * and Jenkins would read those as a space and a parameter separator.
     */
    static URI triggerUri(String jobUrl, Map<String, String> parameters) {
        if (parameters == null || parameters.isEmpty()) return URI.create(jobUrl + "/build");

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(jobUrl + "/buildWithParameters");
        parameters.forEach((name, value) -> builder.queryParam(
                UriUtils.encode(name, StandardCharsets.UTF_8),
                UriUtils.encode(value == null ? "" : value, StandardCharsets.UTF_8)));
        return builder.build(true).toUri();
    }

    /** Jenkins' answer to a plain POST /build on a job that has parameter definitions. */
    static boolean isParameterizedJobRejectingPlainBuild(URI url, RestClientResponseException e) {
        return url.getPath().endsWith("/build")
                && e.getStatusCode().value() == 400
                && e.getResponseBodyAsString().contains("Nothing is submitted");
    }

    private JsonEvent event(String event, String jobName, Map<JSON_LOGGER_FIELDS, Object> logFields) {
        return JsonEvent.of(MODULE_NAME.jenkins, event).fields(logFields)
                .field(JSON_LOGGER_FIELDS.jobName, jobName);
    }

    @SuppressWarnings("unchecked")
    private void addCrumbIfPresent(HttpHeaders headers, JenkinsCredentials credentials) {
        try {
            String url = jenkinsConfig.baseUrl() + "/crumbIssuer/api/json";
            ResponseEntity<Map> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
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
    private int pollQueueForBuildNumber(String queueUrl, Duration timeout, JenkinsCredentials credentials) {
        Instant deadline = Instant.now().plus(timeout);
        String url = queueUrl.endsWith("/") ? queueUrl + "api/json" : queueUrl + "/api/json";

        while (Instant.now().isBefore(deadline)) {
            try {
                ResponseEntity<Map> response = restTemplate.exchange(
                        url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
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
    private BuildResult pollBuildResult(String jobName, int buildNumber, Duration timeout,
                                        JenkinsCredentials credentials) {
        String buildUrl = jobUrl(jobName) + "/" + buildNumber;
        String url = buildUrl + "/api/json";
        Instant deadline = Instant.now().plus(timeout);

        while (Instant.now().isBefore(deadline)) {
            try {
                ResponseEntity<Map> response = restTemplate.exchange(
                        url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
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
    public String consoleTail(String jobName, int buildNumber, int maxChars, JenkinsCredentials credentials) {
        if (buildNumber < 0) return null;
        String url = jobUrl(jobName) + "/" + buildNumber + "/consoleText";
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), String.class);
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
