package ai.msg.deploymentorchestrator.helpers.impl;

import ai.msg.deploymentorchestrator.config.DbTargetConfig;
import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.helpers.DbTargetHelper;
import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;


@RequiredArgsConstructor
@Component
public class DbTargetHelperImpl implements DbTargetHelper {

    private static final Logger log = LogManager.getLogger(DbTargetHelperImpl.class);

    private static final List<String> LABELS = List.of("Aurora (MySQL-compatible)", "MySQL", "PostgreSQL");

    /** Schemas every MySQL-family server carries; nobody runs a release query against them. */
    private static final Set<String> MYSQL_SYSTEM_SCHEMAS =
            Set.of("information_schema", "mysql", "performance_schema", "sys");

    /** Short on purpose: this backs a dropdown, and a designer should not stare at a spinner. */
    private static final int LIST_TIMEOUT_SECONDS = 10;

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

    public List<String> databases(DbEngine engine, String host) {
        if (engine == null) throw new BadRequestException("engine is required");
        if (!isKnownHost(engine, host)) {
            throw new BadRequestException("Host '" + host + "' is not configured for engine " + engine);
        }

        // Postgres needs a database to connect to at all; jdbcUrl falls back to "postgres", which
        // can see pg_database. MySQL-family engines connect without one.
        String jdbcUrl = engine.jdbcUrl(host.trim(), "", LIST_TIMEOUT_SECONDS);
        String sql = engine == DbEngine.POSTGRES
                ? "SELECT datname FROM pg_database WHERE NOT datistemplate AND datallowconn ORDER BY datname"
                : "SHOW DATABASES";

        Properties connectionProps = new Properties();
        connectionProps.put("user", dbTargetConfig.getDbUsername());
        connectionProps.put("password", dbTargetConfig.getDbPassword());

        try (Connection connection = DriverManager.getConnection(jdbcUrl, connectionProps);
             Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(LIST_TIMEOUT_SECONDS);
            List<String> databases = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery(sql)) {
                while (resultSet.next()) {
                    String name = resultSet.getString(1);
                    if (engine != DbEngine.POSTGRES && MYSQL_SYSTEM_SCHEMAS.contains(name.toLowerCase(Locale.ROOT))) continue;
                    databases.add(name);
                }
            }
            return databases.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        }
        catch (SQLException e) {
            log.warn("Listing databases on {} {} failed: {}", engine, host, e.getMessage());
            throw new BadRequestException("Could not list databases on " + host + ": " + e.getMessage());
        }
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
