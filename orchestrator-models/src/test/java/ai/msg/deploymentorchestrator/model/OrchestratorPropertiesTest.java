package ai.msg.deploymentorchestrator.model;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrchestratorPropertiesTest {

    @Test
    void engineKeysMatchHoweverConfigSpellsThem() {
        // A .properties file writes aurora-mysql; an environment variable arrives as AURORAMYSQL,
        // because an env var's underscores become dots. Both have to resolve to the same engine.
        for (String key : List.of("aurora-mysql", "AURORA_MYSQL", "auroramysql", "Aurora-MySQL")) {
            OrchestratorProperties props = new OrchestratorProperties();
            props.getDb().setEngines(Map.of(key, targets("aurora.internal:3306")));
            assertEquals(List.of("aurora.internal:3306"), props.getDb().hostsFor(DbEngine.AURORA_MYSQL),
                    "engine key '" + key + "' should resolve to AURORA_MYSQL");
        }
    }

    @Test
    void anUnconfiguredEngineHasNoHostsRatherThanFailing() {
        OrchestratorProperties props = new OrchestratorProperties();
        assertTrue(props.getDb().hostsFor(DbEngine.POSTGRES).isEmpty());
        assertTrue(props.getDb().hostsFor(null).isEmpty());
    }

    @Test
    void blankHostEntriesAreDropped() {
        // "a,,b," is what a half-edited config value looks like; empty entries must not become
        // hosts that a designer can pick and a release can then fail on.
        OrchestratorProperties props = new OrchestratorProperties();
        props.getDb().setEngines(Map.of("mysql", targets("a", "  ", "b", "")));
        assertEquals(List.of("a", "b"), props.getDb().hostsFor(DbEngine.MYSQL));
    }

    @Test
    void jwtSecretMustBeLongEnoughForHs256() {
        OrchestratorProperties props = new OrchestratorProperties();
        props.getAuth().getJwt().setSecret("too-short");
        assertTrue(!props.getAuth().getJwt().hasUsableSecret());

        props.getAuth().getJwt().setSecret("a".repeat(32));
        assertTrue(props.getAuth().getJwt().hasUsableSecret());
    }

    @Test
    void jenkinsBaseUrlLosesItsTrailingSlashes() {
        // Every Jenkins url is built by concatenation, so a trailing slash would produce //job/...
        OrchestratorProperties props = new OrchestratorProperties();
        props.getJenkins().setUrl("https://jenkins.internal.netomi.com///");
        assertEquals("https://jenkins.internal.netomi.com", props.getJenkins().baseUrl());
    }

    private OrchestratorProperties.EngineTargets targets(String... hosts) {
        OrchestratorProperties.EngineTargets engineTargets = new OrchestratorProperties.EngineTargets();
        engineTargets.setHosts(List.of(hosts));
        return engineTargets;
    }
}
