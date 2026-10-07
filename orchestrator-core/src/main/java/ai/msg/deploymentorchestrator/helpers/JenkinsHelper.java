package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import org.springframework.http.HttpHeaders;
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
 */
public interface JenkinsHelper {

    List<JenkinsJobDto> jobs();

    /** Re-reads the catalogue now — backs the designer's "Refresh jobs" button. */
    List<JenkinsJobDto> refreshJobs();

    /**
     * Live parameter definitions for one job: name, kind, choices, default and description — one
     * entry per input the designer should render.
     */
    List<JobParameterDto> jobParameters(String jobName);

    /**
     * Choices each Active Choices parameter of the job offers for the values picked so far, from
     * the bundled definitions (see JobParamCatalogue). Empty for a job without any.
     */
    Map<String, DynamicChoicesDto> dynamicChoices(String jobName, Map<String, String> values);

    /**
     * Basic-auth headers for the configured Jenkins credential, empty when none is configured.
     *
     * Exposed because build triggering and console polling live in JenkinsBuildService but have to
     * authenticate as the same user against the same Jenkins.
     */
    HttpHeaders authHeaders();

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
