package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.config.DbTargetConfig;
import ai.msg.deploymentorchestrator.helpers.DbTargetHelper;
import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;


@RequiredArgsConstructor
@Component
public class DbTargetHelperImpl implements DbTargetHelper {

    private static final Logger log = LogManager.getLogger(DbTargetHelperImpl.class);

    private static final List<String> LABELS = List.of("Aurora (MySQL-compatible)", "MySQL", "PostgreSQL");

    private final DbTargetConfig dbTargetConfig;

    public List<DbEngineDto> engines() {
        DbEngine[] values = DbEngine.values();
        return Arrays.stream(values)
                .map(engine -> DbEngineDto.builder()
                        .engine(engine)
                        .label(labelFor(engine))
                        .defaultPort(engine.getDefaultPort())
                        .hosts(dbTargetConfig.hostsFor(engine))
                        .build())
                .toList();
    }

    public List<String> hosts(DbEngine engine) {
        return dbTargetConfig.hostsFor(engine);
    }

    public boolean isKnownHost(DbEngine engine, String host) {
        if (engine == null || host == null || host.isBlank()) return false;
        String candidate = bareHost(host);
        return dbTargetConfig.hostsFor(engine).stream().anyMatch(configured -> {
            String configuredBare = bareHost(configured);
            // Exact match including port when the definition names one, host-only match otherwise.
            return configured.equalsIgnoreCase(host.trim()) || configuredBare.equals(candidate);
        });
    }

    public boolean hasCredentials() {
        return dbTargetConfig.getDbUsername() != null && !dbTargetConfig.getDbUsername().isBlank();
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
