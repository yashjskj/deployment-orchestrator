package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.JenkinsHelper;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/** What the designer needs from Jenkins: the job list, and each job's live build parameters. */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/jenkins")
public class JenkinsController {

    private static final Logger log = LogManager.getLogger(JenkinsController.class);

    private final JenkinsHelper jenkinsHelper;

    @GetMapping("/jobs")
    public List<JenkinsJobDto> jobs() {
        return jenkinsHelper.jobs();
    }

    /** Re-reads the catalogue so a newly created Jenkins job appears without a restart. */
    @PostMapping("/jobs/refresh")
    @PreAuthorize("hasAnyRole('SRE', 'RELEASE_MANAGER')")
    public List<JenkinsJobDto> refresh() {
        return jenkinsHelper.refreshJobs();
    }

    /**
     * Live parameter definitions for one job.
     *
     * The job name is a query parameter rather than a path variable because Jenkins folder jobs
     * contain slashes ({@code folder/job}), which a path variable would split.
     */
    @GetMapping("/job-parameters")
    public List<JobParameterDto> jobParameters(@RequestParam("job") String jobName) {
        return jenkinsHelper.jobParameters(jobName);
    }
}
