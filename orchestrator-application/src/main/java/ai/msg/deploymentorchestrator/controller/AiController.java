package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.AiNamingHelper;
import ai.msg.deploymentorchestrator.model.dto.GroupNameRequest;
import ai.msg.deploymentorchestrator.model.dto.NameSuggestionDto;
import ai.msg.deploymentorchestrator.model.dto.NodeNameRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * AI-generated names for designer nodes and groups. Limited to the roles that can edit flows,
 * since nobody else has a name to fill in — and each call costs a model request.
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/ai/names")
@PreAuthorize("hasAnyRole('SRE', 'RELEASE_MANAGER')")
public class AiController {

    private static final Logger log = LogManager.getLogger(AiController.class);

    private final AiNamingHelper aiNamingHelper;

    @PostMapping("/node")
    public NameSuggestionDto nodeName(@Valid @RequestBody NodeNameRequest request) {
        return aiNamingHelper.nodeName(request);
    }

    @PostMapping("/group")
    public NameSuggestionDto groupName(@Valid @RequestBody GroupNameRequest request) {
        return aiNamingHelper.groupName(request);
    }
}
