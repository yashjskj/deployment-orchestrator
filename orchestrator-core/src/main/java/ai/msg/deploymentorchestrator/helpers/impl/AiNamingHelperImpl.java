package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.exception.UpstreamException;
import ai.msg.deploymentorchestrator.helpers.AiNamingHelper;
import ai.msg.deploymentorchestrator.helpers.LlmGatewayClient;
import ai.msg.deploymentorchestrator.model.dto.GroupNameRequest;
import ai.msg.deploymentorchestrator.model.dto.NameSuggestionDto;
import ai.msg.deploymentorchestrator.model.dto.NodeNameRequest;
import ai.msg.deploymentorchestrator.util.StepNaming;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;


@RequiredArgsConstructor
@Component
public class AiNamingHelperImpl implements AiNamingHelper {

    private static final Logger log = LogManager.getLogger(AiNamingHelperImpl.class);

    /** A name is a handful of tokens; the cap only stops a model that ignores the instructions. */
    private static final int MAX_OUTPUT_TOKENS = 40;

    private final LlmGatewayClient llmGatewayClient;

    public NameSuggestionDto nodeName(NodeNameRequest request) {
        StepNaming.FlowContext context = new StepNaming.FlowContext(request.getFlowName(), request.getEnvironment(),
                request.getMetadataKeys(), request.getOtherNames());
        String prompt = StepNaming.describeNode(request.getNode(), request.getStage(), request.getGroupName(), context);
        return new NameSuggestionDto(ask(StepNaming.NODE_INSTRUCTIONS, prompt));
    }

    public NameSuggestionDto groupName(GroupNameRequest request) {
        StepNaming.FlowContext context = new StepNaming.FlowContext(request.getFlowName(), request.getEnvironment(),
                null, request.getOtherNames());
        String prompt = StepNaming.describeGroup(request.getNodes(), request.getStage(), request.isParallel(), context);
        return new NameSuggestionDto(ask(StepNaming.GROUP_INSTRUCTIONS, prompt));
    }

    private String ask(String instructions, String prompt) {
        String raw = llmGatewayClient.complete(instructions, prompt, MAX_OUTPUT_TOKENS);
        String name = StepNaming.sanitize(raw);
        if (name == null) {
            log.warn("LLM gateway answered with no usable name: {}", raw);
            throw new UpstreamException("The LLM gateway did not suggest a usable name");
        }
        return name;
    }
}
