package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Host matching is the check that stops a flow definition from pointing the shared credential at a
 * host nobody sanctioned, so it needs to be neither too strict (rejecting a legitimate host over a
 * port or letter case) nor too loose.
 */
class DbTargetServiceTest {

    private DbTargetService service;

    @BeforeEach
    void setUp() {
        OrchestratorProperties props = new OrchestratorProperties();
        OrchestratorProperties.EngineTargets mysql = new OrchestratorProperties.EngineTargets();
        mysql.setHosts(List.of("db-studio-qa.internal.netomi.com:3306", "db-plain.internal"));
        props.getDb().setEngines(Map.of("mysql", mysql));
        props.getDb().setUsername("orchestrator");
        service = new DbTargetService(props);
    }

    @Test
    void acceptsAConfiguredHostWithOrWithoutItsPort() {
        assertTrue(service.isKnownHost(DbEngine.MYSQL, "db-studio-qa.internal.netomi.com:3306"));
        assertTrue(service.isKnownHost(DbEngine.MYSQL, "db-studio-qa.internal.netomi.com"));
        assertTrue(service.isKnownHost(DbEngine.MYSQL, "db-plain.internal:3306"));
    }

    @Test
    void isCaseInsensitiveAndIgnoresSurroundingWhitespace() {
        assertTrue(service.isKnownHost(DbEngine.MYSQL, "  DB-Plain.Internal  "));
    }

    @Test
    void rejectsAHostThatIsNotConfigured() {
        assertFalse(service.isKnownHost(DbEngine.MYSQL, "prod-db.internal"));
        assertFalse(service.isKnownHost(DbEngine.MYSQL, ""));
        assertFalse(service.isKnownHost(DbEngine.MYSQL, null));
    }

    @Test
    void doesNotLetAHostCrossFromOneEngineToAnother() {
        // The same hostname configured for MySQL must not become a legal Postgres target.
        assertFalse(service.isKnownHost(DbEngine.POSTGRES, "db-plain.internal"));
    }

    @Test
    void listsEveryEngineEvenWhenItHasNoHosts() {
        // The designer needs all engines in the picker so an operator can see that one exists but
        // is not configured, rather than wondering where it went.
        assertEquals(DbEngine.values().length, service.engines().size());
        assertTrue(service.engines().stream().anyMatch(e -> e.getEngine() == DbEngine.POSTGRES
                && e.getHosts().isEmpty()));
        assertTrue(service.hasCredentials());
    }
}
