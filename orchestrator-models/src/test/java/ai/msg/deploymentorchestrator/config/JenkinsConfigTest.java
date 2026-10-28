package ai.msg.deploymentorchestrator.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


class JenkinsConfigTest {

    @Test
    void baseUrlLosesItsTrailingSlashes() {
        // Every Jenkins url is built by concatenation, so a trailing slash would produce //job/...
        JenkinsConfig config = new JenkinsConfig();
        config.setJenkinsUrl("https://jenkins.internal.netomi.com///");
        assertEquals("https://jenkins.internal.netomi.com", config.baseUrl());
    }
}
