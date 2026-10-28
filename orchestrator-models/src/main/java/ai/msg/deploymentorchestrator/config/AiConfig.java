package ai.msg.deploymentorchestrator.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;


/**
 * The in-house LLM gateway, used to name designer nodes and groups from what they do.
 *
 * The gateway speaks the OpenAI Responses API ({@code POST .../v1/responses}) and needs no key from
 * us. Blank url turns AI naming off; the designer then simply keeps whatever names users type.
 */
@Getter
@Setter
@Configuration
public class AiConfig implements Serializable {

    @Value("${orchestrator.ai.gateway-url:}")
    private String gatewayUrl;

    @Value("${orchestrator.ai.model:gpt-5.1-2025-11-13}")
    private String model;

    /** Short on purpose: a name that arrives after the user has moved on is no use to them. */
    @Value("${orchestrator.ai.timeout-seconds:20}")
    private int timeoutSeconds;

    public boolean enabled() {
        return gatewayUrl != null && !gatewayUrl.isBlank();
    }
}
