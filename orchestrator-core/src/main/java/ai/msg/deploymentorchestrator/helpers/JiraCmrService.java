package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.JiraConfig;
import ai.msg.deploymentorchestrator.model.dto.CmrBuildDto;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

/** Reads the service build rows from a Jira CMR's Deployment Steps field. */
@Component
public class JiraCmrService {

    private static final Pattern CMR_KEY = Pattern.compile("(?i)^CMR-?([0-9]+)$");
    private static final Pattern BUILD_NUMBER = Pattern.compile("(?i)Build\\s*Number\\s*:\\s*([0-9]+)");
    private static final Pattern JENKINS_JOB_SEGMENT = Pattern.compile("(?:^|/)job/([^/]+)");

    private final JiraConfig jiraConfig;
    private final RestTemplate restTemplate;

    public JiraCmrService(JiraConfig jiraConfig, @Qualifier("jiraRestTemplate") RestTemplate restTemplate) {
        this.jiraConfig = jiraConfig;
        this.restTemplate = restTemplate;
    }

    @SuppressWarnings("unchecked")
    public List<CmrBuildDto> builds(String cmrNumber) {
        Matcher cmr = CMR_KEY.matcher(cmrNumber == null ? "" : cmrNumber.trim());
        if (!cmr.matches()) throw new ResponseStatusException(BAD_REQUEST, "Enter a CMR number such as CMR-1130");
        if (!jiraConfig.configured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Jira is not configured. Set JIRA_BASE_URL, JIRA_EMAIL and JIRA_API_TOKEN for the backend.");
        }

        String issueKey = "CMR-" + cmr.group(1);
        String field = jiraConfig.getDeploymentStepsField();
        String url = jiraConfig.baseUrl() + "/rest/api/3/issue/" + issueKey
                + "?fields=" + UriUtils.encodeQueryParam(field, StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth(jiraConfig.getEmail(), jiraConfig.getApiToken(), StandardCharsets.UTF_8);
        headers.set("Accept", "application/json");

        final Map<String, Object> issue;
        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET,
                    new HttpEntity<>(headers), Map.class);
            issue = response.getBody();
        } catch (Exception e) {
            // Avoid forwarding Jira's response body: it can contain private issue content.
            throw new ResponseStatusException(BAD_GATEWAY,
                    "Could not read " + issueKey + " from Jira. Check the Jira URL, credentials and issue access.");
        }
        Object fieldsValue = issue == null ? null : issue.get("fields");
        if (!(fieldsValue instanceof Map<?, ?> fields) || fields.get(field) == null) {
            throw new ResponseStatusException(BAD_GATEWAY,
                    issueKey + " has no Deployment Steps field (configured field: " + field + ").");
        }

        List<CmrBuildDto> results = new ArrayList<>();
        walkRows(fields.get(field), results);
        if (results.isEmpty()) {
            throw new ResponseStatusException(BAD_GATEWAY,
                    "No Jenkins job URLs with Build Number rows were found in " + issueKey + " Deployment Steps.");
        }
        return results;
    }

    private void walkRows(Object value, List<CmrBuildDto> results) {
        if (!(value instanceof Map<?, ?> node)) return;
        Object content = node.get("content");
        if (content instanceof List<?> children) {
            String currentService = null;
            String currentBuild = null;
            for (Object child : children) {
                if (child instanceof Map<?, ?> childNode && "tableRow".equals(childNode.get("type"))) {
                    String rowText = text(childNode);
                    Matcher buildMatcher = BUILD_NUMBER.matcher(rowText);
                    if (buildMatcher.find()) {
                        currentBuild = buildMatcher.group(1);
                        currentService = serviceName(rowText);
                    } else if (currentBuild != null) {
                        for (String jobName : jobNames(rowText))
                            results.add(new CmrBuildDto(currentService, jobName, currentBuild));
                    }
                } else {
                    walkRows(child, results);
                }
            }
        }
    }

    private String text(Object value) {
        if (value instanceof String string) return string;
        if (value instanceof Map<?, ?> node) {
            String ownText = node.get("text") instanceof String string ? string : "";
            String url = "inlineCard".equals(node.get("type")) && node.get("attrs") instanceof Map<?, ?> attrs
                    && attrs.get("url") instanceof String link ? link : "";
            return ownText + " " + url + " " + text(node.get("content"));
        }
        if (value instanceof List<?> list) return list.stream().map(this::text).reduce("", (a, b) -> a + " " + b);
        return "";
    }

    private String serviceName(String rowText) {
        Matcher matcher = Pattern.compile("(?i)Name:\\s*(.*?)\\s+Branch:").matcher(rowText);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private List<String> jobNames(String rowText) {
        List<String> names = new ArrayList<>();
        Matcher urlMatcher = Pattern.compile("https?://[^\\s<>]+", Pattern.CASE_INSENSITIVE).matcher(rowText);
        while (urlMatcher.find()) {
            String path = urlMatcher.group().replaceAll("[),.;]+$", "").replaceAll("\\?.*$", "");
            Matcher segment = JENKINS_JOB_SEGMENT.matcher(path);
            List<String> segments = new ArrayList<>();
            while (segment.find()) segments.add(UriUtils.decode(segment.group(1), StandardCharsets.UTF_8));
            if (!segments.isEmpty()) names.add(String.join("/", segments));
        }
        return names;
    }
}
