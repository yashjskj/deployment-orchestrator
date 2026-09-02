package ai.msg.deploymentorchestrator.model.enums;

import lombok.Getter;


/**
 * Engines a DB_QUERY node can target. The host list per engine comes from
 * {@code orchestrator.db.engines.<engine>.hosts} (central config), and every host of
 * every engine is reached with the single shared credential pair
 * {@code orchestrator.db.username} / {@code orchestrator.db.password}.
 */
@Getter
public enum DbEngine {

    AURORA_MYSQL("jdbc:mysql://", 3306, "com.mysql.cj.jdbc.Driver",
            "?useSSL=true&requireSSL=false&allowPublicKeyRetrieval=true&connectTimeout=8000&socketTimeout=%d"),

    MYSQL("jdbc:mysql://", 3306, "com.mysql.cj.jdbc.Driver",
            "?useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=8000&socketTimeout=%d"),

    POSTGRES("jdbc:postgresql://", 5432, "org.postgresql.Driver",
            "?connectTimeout=8&socketTimeout=%d");

    private final String jdbcPrefix;

    private final int defaultPort;

    private final String driverClassName;

    /** Query-string template; the single %d is the socket timeout, in the unit the driver expects. */
    private final String paramsTemplate;

    DbEngine(String jdbcPrefix, int defaultPort, String driverClassName, String paramsTemplate) {
        this.jdbcPrefix = jdbcPrefix;
        this.defaultPort = defaultPort;
        this.driverClassName = driverClassName;
        this.paramsTemplate = paramsTemplate;
    }

    /**
     * Builds the JDBC url for one host/database pair.
     *
     * @param hostAndPort  "host" or "host:port"; the engine default port is used when absent
     * @param database     schema/database to connect to; may be blank for MySQL-family engines
     * @param timeoutSecs  statement socket timeout
     */
    public String jdbcUrl(String hostAndPort, String database, int timeoutSecs) {
        String host = hostAndPort == null ? "" : hostAndPort.trim();
        String port = String.valueOf(defaultPort);
        if (host.contains(":")) {
            String[] parts = host.split(":", 2);
            host = parts[0];
            port = parts[1];
        }
        String db = database == null ? "" : database.trim();
        // Postgres requires a database in the path; MySQL/Aurora happily connect without one.
        if (db.isBlank() && this == POSTGRES) db = "postgres";

        long timeoutValue = this == POSTGRES ? timeoutSecs : timeoutSecs * 1000L;
        return jdbcPrefix + host + ":" + port + "/" + db + String.format(paramsTemplate, timeoutValue);
    }
}
