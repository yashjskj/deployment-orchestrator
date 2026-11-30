package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.JiraCmrService;
import ai.msg.deploymentorchestrator.model.dto.CmrBuildDto;
import ai.msg.deploymentorchestrator.model.dto.CmrBuildsRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/jira")
public class JiraController {

    private final JiraCmrService jiraCmrService;

    @PostMapping("/cmr-builds")
    public List<CmrBuildDto> cmrBuilds(@Valid @RequestBody CmrBuildsRequest request) {
        return jiraCmrService.builds(request.getCmrNumber());
    }
}
