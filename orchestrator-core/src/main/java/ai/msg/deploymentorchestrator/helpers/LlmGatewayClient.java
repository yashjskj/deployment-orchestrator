package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.AiConfig;
import ai.msg.deploymentorchestrator.exception.UpstreamException;
import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;


/**
 * The in-house LLM gateway, which speaks the OpenAI Responses API: POST {model, instructions,
 * input} and read the text out of {@code output[].content[]} items of type {@code output_text}.
 */
@Component
public class LlmGatewayClient {

    private static final Logger log = LogManager.getLogger(LlmGatewayClient.class);

    private final AiConfig aiConfig;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public LlmGatewayClient(AiConfig aiConfig) {
        this.aiConfig = aiConfig;
    }

    public boolean enabled() {
        return aiConfig.enabled();
    }

    /**
     * One single-turn completion.
     *
     * @throws UpstreamException when the gateway is off, unreachable, or answers without text
     */
    public String complete(String instructions, String input, int maxOutputTokens) {
        if (!enabled()) throw new UpstreamException("AI naming is off (orchestrator.ai.gateway-url is not set)");

        ObjectNode body = ObjectMapperConfig.internalMapper().createObjectNode();
        body.put("model", aiConfig.getModel());
        body.put("instructions", instructions);
        body.put("max_output_tokens", maxOutputTokens);
        ArrayNode messages = body.putArray("input");
        messages.addObject().put("role", "user").put("content", input);

        HttpRequest request = HttpRequest.newBuilder(URI.create(aiConfig.getGatewayUrl().trim()))
                .timeout(Duration.ofSeconds(Math.max(1, aiConfig.getTimeoutSeconds())))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamException("Interrupted while waiting for the LLM gateway");
        }
        catch (Exception e) {
            log.warn("LLM gateway unreachable: {}", e.getMessage());
            throw new UpstreamException("The LLM gateway is unreachable: " + e.getMessage());
        }
        if (response.statusCode() != 200) {
            log.warn("LLM gateway answered HTTP {}: {}", response.statusCode(), abbreviate(response.body()));
            throw new UpstreamException("The LLM gateway answered HTTP " + response.statusCode());
        }

        String text = outputText(response.body());
        if (text == null || text.isBlank()) throw new UpstreamException("The LLM gateway returned no text");
        return text;
    }

    /** Concatenated output_text of every assistant message, or null. Package-visible for tests. */
    static String outputText(String json) {
        try {
            JsonNode root = ObjectMapperConfig.internalMapper().readTree(json);
            StringBuilder text = new StringBuilder();
            for (JsonNode item : root.path("output")) {
                if (!"message".equals(item.path("type").asText())) continue;
                for (JsonNode content : item.path("content")) {
                    if ("output_text".equals(content.path("type").asText())) text.append(content.path("text").asText(""));
                }
            }
            return text.isEmpty() ? null : text.toString();
        }
        catch (Exception e) {
            log.warn("Unreadable LLM gateway response: {}", e.getMessage());
            return null;
        }
    }

    private static String abbreviate(String body) {
        if (body == null) return "";
        return body.length() <= 300 ? body : body.substring(0, 300) + "…";
    }
}
