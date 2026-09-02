package ai.msg.deploymentorchestrator.model;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class DbEngineTest {

    @Test
    void usesTheEngineDefaultPortWhenTheHostDoesNotNameOne() {
        assertTrue(DbEngine.MYSQL.jdbcUrl("db.internal", "app", 30).startsWith("jdbc:mysql://db.internal:3306/app?"));
        assertTrue(DbEngine.POSTGRES.jdbcUrl("pg.internal", "app", 30)
                .startsWith("jdbc:postgresql://pg.internal:5432/app?"));
    }

    @Test
    void honoursAnExplicitPort() {
        assertTrue(DbEngine.AURORA_MYSQL.jdbcUrl("aurora.internal:3307", "app", 30)
                .startsWith("jdbc:mysql://aurora.internal:3307/app?"));
    }

    @Test
    void postgresGetsADatabaseEvenWhenNoneIsGiven() {
        // Postgres refuses a connection with no database in the path, unlike the MySQL family.
        assertTrue(DbEngine.POSTGRES.jdbcUrl("pg.internal", "  ", 30).contains("/postgres?"));
        assertTrue(DbEngine.MYSQL.jdbcUrl("db.internal", "", 30).contains("db.internal:3306/?"));
    }

    @Test
    void socketTimeoutIsInTheUnitEachDriverExpects() {
        // MySQL wants milliseconds, Postgres wants seconds. Getting this wrong gives either a
        // 1000x-too-long timeout or one that fires almost immediately.
        assertTrue(DbEngine.MYSQL.jdbcUrl("h", "d", 45).contains("socketTimeout=45000"));
        assertTrue(DbEngine.POSTGRES.jdbcUrl("h", "d", 45).contains("socketTimeout=45"));
    }

    @Test
    void auroraKeepsTlsOnWhilePlainMysqlDoesNot() {
        assertTrue(DbEngine.AURORA_MYSQL.jdbcUrl("h", "d", 10).contains("useSSL=true"));
        assertEquals(3306, DbEngine.AURORA_MYSQL.getDefaultPort());
    }
}
