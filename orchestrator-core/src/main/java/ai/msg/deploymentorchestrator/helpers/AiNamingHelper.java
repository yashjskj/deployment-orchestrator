package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.dto.GroupNameRequest;
import ai.msg.deploymentorchestrator.model.dto.NameSuggestionDto;
import ai.msg.deploymentorchestrator.model.dto.NodeNameRequest;


/**
 * Names designer nodes and groups from what they do, via the in-house LLM gateway.
 *
 * Only ever a suggestion: the designer applies it to names that are blank or were themselves
 * generated, and never to one a person typed.
 */
public interface AiNamingHelper {

    NameSuggestionDto nodeName(NodeNameRequest request);

    NameSuggestionDto groupName(GroupNameRequest request);
}
