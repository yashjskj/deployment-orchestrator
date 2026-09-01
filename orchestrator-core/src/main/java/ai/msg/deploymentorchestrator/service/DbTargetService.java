package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The engine/host catalogue the designer offers for DB_QUERY nodes.
 *
 * Hosts come from central config rather than a table, so onboarding a new database is a config
 * push and not a schema change, and a flow definition can never smuggle in a host that operators
 * have not sanctioned. One shared credential pair reaches all of them, as intended.
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class DbTargetService {

    private static final List<String> LABELS = List.of("Aurora (MySQL-compatible)", "MySQL", "PostgreSQL");

    private final OrchestratorProperties props;

    /** Every engine with the hosts configured for it — engines with no hosts are still listed, empty. */
    public List<DbEngineDto> engines() {
        DbEngine[] values = DbEngine.values();
        return Arrays.stream(values)
                .map(engine -> DbEngineDto.builder()
                        .engine(engine)
                        .label(labelFor(engine))
                        .defaultPort(engine.getDefaultPort())
                        .hosts(props.getDb().hostsFor(engine))
                        .build())
                .toList();
    }

    public List<String> hosts(DbEngine engine) {
        return props.getDb().hostsFor(engine);
    }

    /**
     * Whether a host is one this engine is configured for. Compared case-insensitively and with
     * the port optional on either side, so "db.internal" matches a configured "db.internal:3306".
     */
    public boolean isKnownHost(DbEngine engine, String host) {
        if (engine == null || host == null || host.isBlank()) return false;
        String candidate = bareHost(host);
        return props.getDb().hostsFor(engine).stream().anyMatch(configured -> {
            String configuredBare = bareHost(configured);
            // Exact match including port when the definition names one, host-only match otherwise.
            return configured.equalsIgnoreCase(host.trim()) || configuredBare.equals(candidate);
        });
    }

    /** True when a shared credential is configured at all — surfaced so the UI can warn early. */
    public boolean hasCredentials() {
        return props.getDb().getUsername() != null && !props.getDb().getUsername().isBlank();
    }

    private String bareHost(String hostAndPort) {
        String host = hostAndPort == null ? "" : hostAndPort.trim().toLowerCase(Locale.ROOT);
        int colon = host.indexOf(':');
        return colon < 0 ? host : host.substring(0, colon);
    }

    private String labelFor(DbEngine engine) {
        int index = engine.ordinal();
        return index < LABELS.size() ? LABELS.get(index) : engine.name();
    }
}
