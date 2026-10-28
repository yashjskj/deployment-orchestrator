package ai.msg.deploymentorchestrator.helpers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;


class LlmGatewayClientTest {

    @Test
    void readsTheTextOutOfAResponsesApiAnswer() {
        // Trimmed from a real llm-gw-qa answer: a reasoning item may precede the message.
        String body = """
                {"object":"response","status":"completed","output":[
                  {"type":"reasoning","summary":[]},
                  {"type":"message","role":"assistant","content":[
                    {"type":"output_text","annotations":[],"text":"Deploy Checkout Service to Prod"}]}]}""";
        assertEquals("Deploy Checkout Service to Prod", LlmGatewayClient.outputText(body));
    }

    @Test
    void hasNothingToSayForAnAnswerWithoutText() {
        assertNull(LlmGatewayClient.outputText("{\"output\":[]}"));
        assertNull(LlmGatewayClient.outputText("not json"));
    }
}
