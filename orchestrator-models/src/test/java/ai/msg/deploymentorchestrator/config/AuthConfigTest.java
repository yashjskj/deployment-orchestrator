package ai.msg.deploymentorchestrator.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class AuthConfigTest {

    @Test
    void jwtSecretMustBeLongEnoughForHs256() {
        AuthConfig config = new AuthConfig();
        config.setJwtSecret("too-short");
        assertFalse(config.hasUsableSecret());

        config.setJwtSecret("a".repeat(32));
        assertTrue(config.hasUsableSecret());
    }
}
