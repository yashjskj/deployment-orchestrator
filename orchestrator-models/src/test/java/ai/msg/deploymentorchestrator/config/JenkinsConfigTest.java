package ai.msg.deploymentorchestrator.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class JenkinsConfigTest {

    @Test
    void baseUrlLosesItsTrailingSlashes() {
        // Every Jenkins url is built by concatenation, so a trailing slash would produce //job/...
        JenkinsConfig config = new JenkinsConfig();
        config.setJenkinsUrl("https://jenkins.internal.netomi.com///");
        assertEquals("https://jenkins.internal.netomi.com", config.baseUrl());
    }

    @Test
    void authIsOnlyAttemptedWhenBothHalvesOfTheCredentialArePresent() {
        JenkinsConfig config = new JenkinsConfig();
        assertFalse(config.hasAuth());

        config.setJenkinsUser("orchestrator");
        assertFalse(config.hasAuth());

        config.setJenkinsToken("a-token");
        assertTrue(config.hasAuth());
    }
}
