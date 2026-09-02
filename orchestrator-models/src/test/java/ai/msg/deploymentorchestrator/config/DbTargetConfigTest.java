package ai.msg.deploymentorchestrator.config;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class DbTargetConfigTest {

    @Test
    void eachEngineReadsItsOwnHostList() {
        // One property per engine, so a host configured for mysql must never be offered for
        // aurora-mysql — the two are separate estates that happen to speak the same protocol.
        DbTargetConfig config = new DbTargetConfig();
        config.setMysqlHosts(List.of("db-plain.internal:3306"));
        config.setAuroraMysqlHosts(List.of("aurora.internal:3306"));

        assertEquals(List.of("db-plain.internal:3306"), config.hostsFor(DbEngine.MYSQL));
        assertEquals(List.of("aurora.internal:3306"), config.hostsFor(DbEngine.AURORA_MYSQL));
    }

    @Test
    void anUnconfiguredEngineHasNoHostsRatherThanFailing() {
        DbTargetConfig config = new DbTargetConfig();
        assertTrue(config.hostsFor(DbEngine.POSTGRES).isEmpty());
        assertTrue(config.hostsFor(null).isEmpty());
    }

    @Test
    void blankHostEntriesAreDropped() {
        // "a,,b," is what a half-edited config value looks like; empty entries must not become
        // hosts that a designer can pick and a release can then fail on.
        DbTargetConfig config = new DbTargetConfig();
        config.setMysqlHosts(List.of("a", "  ", "b", ""));
        assertEquals(List.of("a", "b"), config.hostsFor(DbEngine.MYSQL));
    }
}
