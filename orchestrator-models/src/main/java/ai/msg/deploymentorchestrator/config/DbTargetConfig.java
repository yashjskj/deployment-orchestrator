package ai.msg.deploymentorchestrator.config;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;
import java.util.List;


/**
 * Query targets for DB_QUERY nodes.
 *
 * One credential pair is used for every host of every engine — create the same
 * username/password on each host, as intended. A flow definition never carries credentials, only
 * engine + host + query.
 *
 * Hosts are comma-separated, as "host" or "host:port"; the engine default port is used when the
 * port is omitted. There is one property per engine because {@link DbEngine} is a closed set.
 */
@Getter
@Setter
@Configuration
public class DbTargetConfig implements Serializable {

    @Value("${orchestrator.db.username:}")
    private String dbUsername;

    @Value("${orchestrator.db.password:}")
    private String dbPassword;

    @Value("${orchestrator.db.engines.aurora-mysql.hosts:}")
    private List<String> auroraMysqlHosts;

    @Value("${orchestrator.db.engines.mysql.hosts:}")
    private List<String> mysqlHosts;

    @Value("${orchestrator.db.engines.postgres.hosts:}")
    private List<String> postgresHosts;

    /** Hosts configured for an engine, or an empty list when the engine is not configured. */
    public List<String> hostsFor(DbEngine engine) {
        if (engine == null) return List.of();
        List<String> hosts = switch (engine) {
            case AURORA_MYSQL -> auroraMysqlHosts;
            case MYSQL -> mysqlHosts;
            case POSTGRES -> postgresHosts;
        };
        // "a,,b," is what a half-edited config value looks like; empty entries must not become
        // hosts that a designer can pick and a release can then fail on.
        return hosts == null ? List.of()
                             : hosts.stream().map(String::trim).filter(host -> !host.isBlank()).toList();
    }
}
