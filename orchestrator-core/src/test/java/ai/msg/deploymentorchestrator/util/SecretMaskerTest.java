package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class SecretMaskerTest {

    @Test
    void secretsManagerPayloadKeepsItsKeysAndLosesEveryValue() {
        // The JSON_STRING example from config-manager-operation-execution-new: "pin" and
        // "company" would never be caught by a key-name list.
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("ACTION", "create-update-secret-with-version");
        parameters.put("JSON_STRING",
                "{\n  \"username\": \"test\",\n  \"pin\": 1001,\n  \"company\": \"netomi\",\n  \"password\": \"test@123\"\n}");

        Map<String, Object> masked = SecretMasker.maskParameters(parameters);

        assertEquals("create-update-secret-with-version", masked.get("ACTION"));
        assertEquals("{\"username\":\"****\",\"pin\":\"****\",\"company\":\"****\",\"password\":\"****\"}",
                masked.get("JSON_STRING"));
    }

    @Test
    void nestedJsonAndArraysAreMaskedAllTheWayDown() {
        assertEquals("{\"db\":{\"hosts\":[\"****\",\"****\"],\"port\":\"****\"},\"empty\":null}",
                SecretMasker.maskValue("{\"db\":{\"hosts\":[\"a\",\"b\"],\"port\":3306},\"empty\":null}"));
    }

    @Test
    void aSensitiveParameterNameMasksTheWholeValue() {
        Map<String, Object> masked = SecretMasker.maskParameters(Map.of(
                "DB_PASSWORD", "hunter2", "GITHUB_TOKEN", "ghp_x", "api-key", "k", "ENV", "prod"));

        assertEquals("****", masked.get("DB_PASSWORD"));
        assertEquals("****", masked.get("GITHUB_TOKEN"));
        assertEquals("****", masked.get("api-key"));
        assertEquals("prod", masked.get("ENV"));
    }

    @Test
    void namesThatOnlyReferToASecretStayReadable() {
        Map<String, Object> masked = SecretMasker.maskParameters(Map.of(
                "SECRET_NAME", "prod/app", "SECRET_ARN", "arn:aws:x", "SESSION_ID", "s1"));

        assertEquals("prod/app", masked.get("SECRET_NAME"));
        assertEquals("arn:aws:x", masked.get("SECRET_ARN"));
        assertEquals("****", masked.get("SESSION_ID"));
    }

    @Test
    void plainValuesAreLeftAlone() {
        assertEquals("CMR-221", SecretMasker.maskValue("CMR-221"));
        assertEquals("{not json", SecretMasker.maskValue("{not json"));
    }

    @Test
    void curlCommandsLoseHeadersAndBasicAuth() {
        String masked = SecretMasker.maskText(
                "curl -u admin:s3cret -H 'Authorization: Bearer abc.def' -H 'X-Api-Key: k1' "
                        + "-H 'Content-Type: application/json' https://x/api?token=t1&env=prod");

        assertFalse(masked.contains("s3cret"), masked);
        assertFalse(masked.contains("abc.def"), masked);
        assertFalse(masked.contains("k1"), masked);
        assertFalse(masked.contains("t1"), masked);
        assertTrue(masked.contains("-u admin:****"), masked);
        assertTrue(masked.contains("Content-Type: application/json"), masked);
        assertTrue(masked.contains("env=prod"), masked);
    }

    @Test
    void sensitiveJsonPairsInsideFreeTextAreMasked() {
        assertEquals("Jenkins said {\"apiToken\":\"****\",\"user\":\"bob\"}",
                SecretMasker.maskText("Jenkins said {\"apiToken\":\"xyz\",\"user\":\"bob\"}"));
    }

    @Test
    void ordinaryTextIsUntouched() {
        String text = "job: config-update\nBuild #12 finished: SUCCESS\nbuild: https://jenkins/job/x/12";
        assertEquals(text, SecretMasker.maskText(text));
    }
}
