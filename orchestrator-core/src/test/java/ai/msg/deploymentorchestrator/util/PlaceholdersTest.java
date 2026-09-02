package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PlaceholdersTest {

    @Test
    void substitutesKnownKeys() {
        assertEquals("deploy v1.2.3 to prod",
                Placeholders.resolve("deploy ${TAG} to ${ENV}", Map.of("TAG", "v1.2.3", "ENV", "prod")));
    }

    @Test
    void leavesUnknownKeysVisiblyUnresolved() {
        // Blanking an unknown key would quietly send an empty build parameter or run
        // "WHERE name = ''", which is far worse than a placeholder somebody can see went unfilled.
        assertEquals("deploy ${TAG}", Placeholders.resolve("deploy ${TAG}", Map.of("OTHER", "x")));
    }

    @Test
    void aValueContainingDollarSignsIsNotReinterpreted() {
        assertEquals("pw=$1$abc", Placeholders.resolve("pw=${P}", Map.of("P", "$1$abc")));
    }

    @Test
    void handlesNullsAndEmptyMaps() {
        assertNull(Placeholders.resolve(null, Map.of("A", "b")));
        assertEquals("${A}", Placeholders.resolve("${A}", Map.of()));
        assertEquals("${A}", Placeholders.resolve("${A}", null));
    }

    @Test
    void truncateMarksWhatItCut() {
        String truncated = Placeholders.truncate("x".repeat(100), 10);
        assertTrue(truncated.startsWith("x".repeat(10)));
        assertTrue(truncated.contains("truncated at 10 characters"));
        assertEquals("short", Placeholders.truncate("short", 10));
        assertNull(Placeholders.truncate(null, 10));
    }
}
