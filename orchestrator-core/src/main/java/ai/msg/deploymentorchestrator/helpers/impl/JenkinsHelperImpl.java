package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.config.JenkinsConfig;
import ai.msg.deploymentorchestrator.helpers.JenkinsCredentials;
import ai.msg.deploymentorchestrator.helpers.JenkinsHelper;
import ai.msg.deploymentorchestrator.helpers.JobParamCatalogue;
import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;


@RequiredArgsConstructor
@Component
public class JenkinsHelperImpl implements JenkinsHelper {

    private static final Logger log = LogManager.getLogger(JenkinsHelperImpl.class);

    private final JenkinsConfig jenkinsConfig;

    private final RestTemplate restTemplate;

    private final JobParamCatalogue jobParamCatalogue;

    private volatile List<JenkinsJobDto> cachedJobs = List.of();

    // No fetch at startup: there is no service credential any more, so the catalogue is first read
    // with the credentials of whoever opens the designer.

    public List<JenkinsJobDto> jobs(JenkinsCredentials credentials) {
        if (cachedJobs.isEmpty()) cachedJobs = fetchJobsFromJenkins(credentials);
        return cachedJobs;
    }

    public List<JenkinsJobDto> refreshJobs(JenkinsCredentials credentials) {
        cachedJobs = fetchJobsFromJenkins(credentials);
        return cachedJobs;
    }

    @SuppressWarnings("unchecked")
    public String verify(JenkinsCredentials credentials) {
        String url = jenkinsConfig.baseUrl() + "/me/api/json?tree=id";
        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
            Map<String, Object> body = response.getBody();
            // Jenkins answers /me for an anonymous caller too, as "anonymous", when anonymous read is
            // allowed — so a 200 alone does not prove the token was accepted.
            String id = body == null ? null : String.valueOf(body.get("id"));
            if (id == null || "anonymous".equalsIgnoreCase(id)) throw credentials.rejected();
            if (!id.equalsIgnoreCase(credentials.username())) {
                log.info("Jenkins token for {} belongs to Jenkins user '{}'", credentials.username(), id);
            }
            return id;
        }
        catch (Exception e) {
            if (JenkinsCredentials.isRejection(e)) throw credentials.rejected();
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    private List<JenkinsJobDto> fetchJobsFromJenkins(JenkinsCredentials credentials) {
        String url = jenkinsConfig.baseUrl() + "/api/json?tree=jobs[name,url,color]";
        try {
            ResponseEntity<Map> response =
                    restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
            Map<String, Object> body = response.getBody();
            List<Map<String, Object>> jobs = body == null
                    ? List.of()
                    : (List<Map<String, Object>>) body.getOrDefault("jobs", List.of());

            Pattern filter = compileFilter(jenkinsConfig.getJenkinsJobFilterRegex());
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
            if (JenkinsCredentials.isRejection(e)) throw credentials.rejected();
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

    public List<JobParameterDto> jobParameters(String jobName, JenkinsCredentials credentials) {
        List<JobParameterDto> live = liveJobParameters(jobName, credentials);
        if (!jobParamCatalogue.covers(jobName)) return live;
        // Live Jenkins stays authoritative for which parameters exist; the catalogue only adds the
        // Active Choices choices REST cannot provide — or stands in entirely when Jenkins is down.
        return live.isEmpty() ? jobParamCatalogue.parameters(jobName) : jobParamCatalogue.enrich(jobName, live);
    }

    public Map<String, DynamicChoicesDto> dynamicChoices(String jobName, Map<String, String> values) {
        return jobParamCatalogue.choices(jobName, values);
    }

    @SuppressWarnings("unchecked")
    private List<JobParameterDto> liveJobParameters(String jobName, JenkinsCredentials credentials) {
        String url = jenkinsConfig.baseUrl() + "/job/" + JenkinsHelper.encodeJobPath(jobName)
                + "/api/json?tree=property[parameterDefinitions[name,type,choices,defaultParameterValue[value],description]]";
        try {
            ResponseEntity<Map> response =
                    restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(credentials.authHeaders()), Map.class);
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
            if (JenkinsCredentials.isRejection(e)) throw credentials.rejected();
            log.warn("Jenkins parameter fetch for job '{}' failed: {}", jobName, e.getMessage());
            return List.of();
        }
    }
}
