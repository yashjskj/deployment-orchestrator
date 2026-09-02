package ai.msg.deploymentorchestrator.model.flow;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * A SQL statement to run against one of the hosts configured for {@code engine}.
 *
 * Credentials are never part of a flow definition: every host is reached with the single shared
 * {@code orchestrator.db.username} / {@code orchestrator.db.password} pair from central config.
 */
/*
 * Deliberately no @AllArgsConstructor on the flow models.
 *
 * Spring Boot 4 configures Jackson with properties-based constructor detection, so a single
 * argument-taking constructor is treated as the creator. With one present, a JSON object that
 * omits a field gets the JVM default for it instead of the field initializer — which silently
 * turned `enabled`, `waitForCompletion` and `failOnHttpError` to false on every definition that
 * did not spell them out. Leaving the no-args constructor as the only one forces setter binding,
 * so the initializers below are the real defaults.
 */
@Data
@NoArgsConstructor
public class DbQuerySpec {

    private DbEngine engine;

    /** One of the hosts advertised for this engine by GET /api/db/engines ("host" or "host:port"). */
    private String host;

    private String database;

    private String query;

    /**
     * When true the statement runs on a read-only connection, so a SELECT typo'd as an UPDATE
     * is rejected by the server rather than silently mutating data.
     */
    private boolean readOnly = false;
}
