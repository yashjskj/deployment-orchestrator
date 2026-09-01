package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Reads the Jenkins job catalogue and, per job, its live build-parameter definitions.
 *
 * The job list is cached because it changes rarely and the designer asks for it on every page
 * load; parameter definitions are deliberately *not* cached, because a job gaining or changing a
 * parameter has to show up in the editor immediately — that is what "fetch the build parameters
 * dynamically" has to mean for the designer to be trustworthy.
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class JenkinsService {

    private final OrchestratorProperties props;

    private final RestTemplate restTemplate;

    private volatile List<JenkinsJobDto> cachedJobs = List.of();

    @PostConstruct
    void init() {
        // Never let an unreachable Jenkins stop the app from booting: the designer degrades to an
        // empty job list, and Refresh picks it up once Jenkins is back.
        cachedJobs = fetchJobsFromJenkins();
    }

    public List<JenkinsJobDto> jobs() {
        return cachedJobs;
    }

    /** Re-reads the catalogue now — backs the designer's "Refresh jobs" button. */
    public List<JenkinsJobDto> refreshJobs() {
        cachedJobs = fetchJobsFromJenkins();
        return cachedJobs;
    }

    private HttpEntity<Void> authEntity() {
        return new HttpEntity<>(authHeaders());
    }

    HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        OrchestratorProperties.Jenkins jenkins = props.getJenkins();
        if (jenkins.hasAuth()) {
            String creds = jenkins.getUser() + ":" + jenkins.getToken();
            headers.set("Authorization",
                    "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8)));
        }
        return headers;
    }

    @SuppressWarnings("unchecked")
    private List<JenkinsJobDto> fetchJobsFromJenkins() {
        String url = props.getJenkins().baseUrl() + "/api/json?tree=jobs[name,url,color]";
        try {
            ResponseEntity<Map> response =
                    restTemplate.exchange(url, HttpMethod.GET, authEntity(), Map.class);
            Map<String, Object> body = response.getBody();
            List<Map<String, Object>> jobs = body == null
                    ? List.of()
                    : (List<Map<String, Object>>) body.getOrDefault("jobs", List.of());

            Pattern filter = compileFilter(props.getJenkins().getJobFilterRegex());
            List<JenkinsJobDto> matched = new ArrayList<>();
            for (Map<String, Object> job : jobs) {
                String name = String.valueOf(job.getOrDefault("name", ""));
                if (name.isBlank() || !filter.matcher(name).matches()) continue;
                matched.add(JenkinsJobDto.builder()
                        .name(name)
                        .url(String.valueOf(job.getOrDefault("url", "")))
                        .color(String.valueOf(job.getOrDefault("color", "")))
                        .build());
            }
            log.info("Jenkins catalogue: {} job(s) available to the designer", matched.size());
            return matched;
        }
        catch (Exception e) {
            log.warn("Jenkins job list fetch from {} failed: {}", url, e.getMessage());
            return cachedJobs;
        }
    }

    private Pattern compileFilter(String regex) {
        try {
            return Pattern.compile(regex == null || regex.isBlank() ? ".*" : regex);
        }
        catch (PatternSyntaxException e) {
            log.warn("orchestrator.jenkins.job-filter-regex '{}' is not a valid regex — keeping every job", regex);
            return Pattern.compile(".*");
        }
    }

    /**
     * Live parameter definitions for one job: name, kind, choices, default and description — one
     * entry per input the designer should render.
     */
    @SuppressWarnings("unchecked")
    public List<JobParameterDto> jobParameters(String jobName) {
        String url = props.getJenkins().baseUrl() + "/job/" + encodeJobPath(jobName)
                + "/api/json?tree=property[parameterDefinitions[name,type,choices,defaultParameterValue[value],description]]";
        try {
            ResponseEntity<Map> response =
                    restTemplate.exchange(url, HttpMethod.GET, authEntity(), Map.class);
            Map<String, Object> body = response.getBody();
            List<Map<String, Object>> properties = body == null
                    ? List.of()
                    : (List<Map<String, Object>>) body.getOrDefault("property", List.of());

            for (Map<String, Object> property : properties) {
                List<Map<String, Object>> definitions =
                        (List<Map<String, Object>>) property.getOrDefault("parameterDefinitions", List.of());
                if (definitions.isEmpty()) continue;

                List<JobParameterDto> parameters = new ArrayList<>();
                for (Map<String, Object> definition : definitions) {
                    Map<String, Object> defaultParameter =
                            (Map<String, Object>) definition.get("defaultParameterValue");
                    String defaultValue = defaultParameter != null && defaultParameter.get("value") != null
                            ? String.valueOf(defaultParameter.get("value"))
                            : "";
                    parameters.add(JobParameterDto.builder()
                            .name(String.valueOf(definition.getOrDefault("name", "")))
                            .type(String.valueOf(definition.getOrDefault("type", "StringParameterDefinition")))
                            .choices((List<String>) definition.getOrDefault("choices", List.of()))
                            .defaultValue(defaultValue)
                            .description(String.valueOf(definition.getOrDefault("description", "")))
                            .build());
                }
                return parameters;
            }
            // A job with no parameterDefinitions property is simply parameterless.
            return List.of();
        }
        catch (Exception e) {
            log.warn("Jenkins parameter fetch for job '{}' failed: {}", jobName, e.getMessage());
            return List.of();
        }
    }

    /**
     * Jenkins addresses folders as /job/a/job/b, so a name already containing a slash is a path
     * whose separators must survive while each segment is still encoded — job names are allowed
     * to contain spaces and other characters that are not legal in a path segment.
     */
    public static String encodeJobPath(String jobName) {
        if (jobName == null) return "";
        StringBuilder path = new StringBuilder();
        for (String segment : jobName.split("/")) {
            if (segment.isBlank()) continue;
            if (!path.isEmpty()) path.append("/job/");
            path.append(UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8));
        }
        return path.toString();
    }
}
