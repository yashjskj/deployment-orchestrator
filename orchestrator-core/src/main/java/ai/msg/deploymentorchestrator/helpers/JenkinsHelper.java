package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;


/**
 * Reads the Jenkins job catalogue and, per job, its live build-parameter definitions.
 *
 * The job list is cached because it changes rarely and the designer asks for it on every page
 * load; parameter definitions are deliberately *not* cached, because a job gaining or changing a
 * parameter has to show up in the editor immediately — that is what "fetch the build parameters
 * dynamically" has to mean for the designer to be trustworthy.
 *
 * Every call is made with the caller's own {@link JenkinsCredentials}; one Jenkins rejects throws
 * JenkinsTokenException(JENKINS_TOKEN_INVALID) instead of degrading to an empty answer, because an
 * empty job list caused by a bad token looks exactly like a Jenkins with no jobs.
 */
public interface JenkinsHelper {

    /**
     * The cached job list, read from Jenkins with these credentials the first time anyone asks.
     * Shared between users: the list is the same for everyone who can see the jobs at all.
     */
    List<JenkinsJobDto> jobs(JenkinsCredentials credentials);

    /** Re-reads the catalogue now — backs the designer's "Refresh jobs" button. */
    List<JenkinsJobDto> refreshJobs(JenkinsCredentials credentials);

    /**
     * Live parameter definitions for one job: name, kind, choices, default and description — one
     * entry per input the designer should render.
     */
    List<JobParameterDto> jobParameters(String jobName, JenkinsCredentials credentials);

    /**
     * Choices each Active Choices parameter of the job offers for the values picked so far, from
     * the bundled definitions (see JobParamCatalogue). Empty for a job without any.
     */
    Map<String, DynamicChoicesDto> dynamicChoices(String jobName, Map<String, String> values);

    /**
     * Confirms Jenkins accepts the credentials, via /me/api/json.
     *
     * @return the Jenkins user id the token belongs to
     * @throws ai.msg.deploymentorchestrator.exception.JenkinsTokenException when Jenkins rejects it
     */
    String verify(JenkinsCredentials credentials);

    /**
     * Jenkins addresses folders as /job/a/job/b, so a name already containing a slash is a path
     * whose separators must survive while each segment is still encoded — job names are allowed
     * to contain spaces and other characters that are not legal in a path segment.
     *
     * Static because it is a pure function of the name and is needed by callers that build Jenkins
     * urls without holding a helper instance.
     */
    static String encodeJobPath(String jobName) {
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
