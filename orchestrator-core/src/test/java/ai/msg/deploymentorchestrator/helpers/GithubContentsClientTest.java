package ai.msg.deploymentorchestrator.helpers;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;


class GithubContentsClientTest {

    @Test
    void keepsFilesOnlyAndDropsTheirExtension() {
        // Matches the Scriptler script: findAll { it.type == "file" }, name up to the last dot.
        String body = """
                [
                  {"type": "file", "name": "ds-core-app.json"},
                  {"type": "dir",  "name": "archive"},
                  {"type": "file", "name": "my.service.yaml"},
                  {"type": "file", "name": "README"}
                ]""";
        assertEquals(List.of("ds-core-app", "my.service", "README"), GithubContentsClient.parseFileNames(body));
    }
}
