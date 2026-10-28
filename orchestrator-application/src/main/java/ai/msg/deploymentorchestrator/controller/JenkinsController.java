package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.JenkinsCredentialHelper;
import ai.msg.deploymentorchestrator.helpers.JenkinsHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JenkinsJobDto;
import ai.msg.deploymentorchestrator.model.dto.JenkinsTokenStatusDto;
import ai.msg.deploymentorchestrator.model.dto.JobChoicesRequest;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import ai.msg.deploymentorchestrator.model.dto.SaveJenkinsTokenRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


/**
 * What the designer needs from Jenkins — the job list and each job's live build parameters — plus
 * the caller's own Jenkins token, which every one of those calls is made with.
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/jenkins")
public class JenkinsController {

    private static final Logger log = LogManager.getLogger(JenkinsController.class);

    private final JenkinsHelper jenkinsHelper;

    private final JenkinsCredentialHelper jenkinsCredentialHelper;

    @GetMapping("/jobs")
    public List<JenkinsJobDto> jobs(@AuthenticationPrincipal AuthUser user) {
        return jenkinsCredentialHelper.call(user.getEmail(), jenkinsHelper::jobs);
    }

    /** Re-reads the catalogue so a newly created Jenkins job appears without a restart. */
    @PostMapping("/jobs/refresh")
    @PreAuthorize("hasAnyRole('SRE', 'RELEASE_MANAGER')")
    public List<JenkinsJobDto> refresh(@AuthenticationPrincipal AuthUser user) {
        return jenkinsCredentialHelper.call(user.getEmail(), jenkinsHelper::refreshJobs);
    }

    /**
     * Live parameter definitions for one job.
     *
     * The job name is a query parameter rather than a path variable because Jenkins folder jobs
     * contain slashes ({@code folder/job}), which a path variable would split.
     */
    @GetMapping("/job-parameters")
    public List<JobParameterDto> jobParameters(@RequestParam("job") String jobName,
                                               @AuthenticationPrincipal AuthUser user) {
        return jenkinsCredentialHelper.call(user.getEmail(),
                credentials -> jenkinsHelper.jobParameters(jobName, credentials));
    }

    /**
     * Re-evaluates the job's Active Choices parameters for the values picked so far — the designer
     * calls this when a value a reactive parameter references changes (CLOUD → REGION → ENV).
     */
    @PostMapping("/job-parameters/choices")
    public Map<String, DynamicChoicesDto> jobChoices(@RequestBody JobChoicesRequest request) {
        return jenkinsHelper.dynamicChoices(request.getJob(), request.getValues());
    }

    /** The caller's own token status — never the token. Any role may hold one. */
    @GetMapping("/token")
    public JenkinsTokenStatusDto tokenStatus(@AuthenticationPrincipal AuthUser user) {
        return jenkinsCredentialHelper.status(user.getEmail());
    }

    /**
     * Sets or replaces the caller's token, used with their sign-in email as the Jenkins username.
     * Verified against Jenkins before it is stored; there is no way to set someone else's.
     */
    @PutMapping("/token")
    public JenkinsTokenStatusDto saveToken(@Valid @RequestBody SaveJenkinsTokenRequest request,
                                           @AuthenticationPrincipal AuthUser user) {
        return jenkinsCredentialHelper.save(user.getEmail(), request.getToken(), user);
    }

    @DeleteMapping("/token")
    public JenkinsTokenStatusDto deleteToken(@AuthenticationPrincipal AuthUser user) {
        jenkinsCredentialHelper.delete(user.getEmail(), user);
        return jenkinsCredentialHelper.status(user.getEmail());
    }
}
