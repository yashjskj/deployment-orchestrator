package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;

import java.util.List;


/**
 * The engine/host catalogue the designer offers for DB_QUERY nodes.
 *
 * Hosts come from central config rather than a table, so onboarding a new database is a config
 * push and not a schema change, and a flow definition can never smuggle in a host that operators
 * have not sanctioned. One shared credential pair reaches all of them, as intended.
 */
public interface DbTargetHelper {

    /** Every engine with the hosts configured for it — engines with no hosts are still listed, empty. */
    List<DbEngineDto> engines();

    List<String> hosts(DbEngine engine);

    /**
     * Whether a host is one this engine is configured for. Compared case-insensitively and with
     * the port optional on either side, so "db.internal" matches a configured "db.internal:3306".
     */
    boolean isKnownHost(DbEngine engine, String host);

    /** True when a shared credential is configured at all — surfaced so the UI can warn early. */
    boolean hasCredentials();
}
