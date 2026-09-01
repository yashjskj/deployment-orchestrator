package ai.msg.deploymentorchestrator.service.executor;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.DbQuerySpec;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.service.DbTargetService;
import ai.msg.deploymentorchestrator.util.Placeholders;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Runs a SQL statement against one of the hosts configured for the node's engine.
 *
 * Connections are opened per statement rather than pooled: these are arbitrary operator-chosen
 * hosts across three engines, not this application's own database, and a release touches each
 * one a handful of times. Pooling them would mean holding idle connections open to production
 * databases for the lifetime of the process.
 *
 * The host must be one central config advertises for that engine — a definition cannot name an
 * arbitrary host and have the shared credential tried against it.
 */
@Slf4j
@RequiredArgsConstructor
@Component
public class DbQueryNodeExecutor implements NodeExecutor {

    private final OrchestratorProperties props;

    private final DbTargetService dbTargetService;

    @Override
    public NodeType supportedType() {
        return NodeType.DB_QUERY;
    }

    @Override
    public NodeOutcome execute(FlowNode node, NodeExecutionContext context) {
        DbQuerySpec spec = node.getDbQuery();
        if (spec == null || spec.getEngine() == null) {
            return NodeOutcome.failed(null, null, "Node '" + node.getName() + "' has no database engine selected", null);
        }
        if (spec.getHost() == null || spec.getHost().isBlank()) {
            return NodeOutcome.failed(null, null, "Node '" + node.getName() + "' has no host selected", null);
        }
        if (spec.getQuery() == null || spec.getQuery().isBlank()) {
            return NodeOutcome.failed(null, null, "Node '" + node.getName() + "' has no query", null);
        }

        DbEngine engine = spec.getEngine();
        String host = spec.getHost().trim();
        if (!dbTargetService.isKnownHost(engine, host)) {
            return NodeOutcome.failed(null, null,
                    "Host '" + host + "' is not configured for engine " + engine
                            + " (orchestrator.db.engines." + engine.name().toLowerCase().replace('_', '-') + ".hosts)",
                    null);
        }

        String query = Placeholders.resolve(spec.getQuery().trim(), context.metadata());
        String database = Placeholders.resolve(
                spec.getDatabase() == null ? "" : spec.getDatabase().trim(), context.metadata());

        int timeoutSeconds = node.getTimeoutSeconds() > 0
                ? node.getTimeoutSeconds()
                : props.getExecution().getDbQueryTimeoutSeconds();

        String jdbcUrl = engine.jdbcUrl(host, database, timeoutSeconds);
        String target = engine + " " + host + (database.isBlank() ? "" : "/" + database);
        String request = "engine: " + engine + "\nhost: " + host
                + "\ndatabase: " + (database.isBlank() ? "(none)" : database)
                + "\nread-only: " + spec.isReadOnly()
                + "\n\n" + query;

        Properties connectionProps = new Properties();
        connectionProps.put("user", props.getDb().getUsername());
        connectionProps.put("password", props.getDb().getPassword());

        try (Connection connection = DriverManager.getConnection(jdbcUrl, connectionProps)) {
            if (spec.isReadOnly()) {
                // Enforced by the server, so a SELECT that is actually an UPDATE is rejected
                // rather than quietly applied.
                connection.setReadOnly(true);
            }
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(timeoutSeconds);
                boolean hasResultSet = statement.execute(query);
                String response = hasResultSet
                        ? renderResultSet(statement.getResultSet())
                        : "updated " + statement.getUpdateCount() + " row(s)";
                log.info("DB query node on {} succeeded", target);
                return NodeOutcome.ok(request,
                        Placeholders.truncate(response, props.getExecution().getMaxResponseChars()), target);
            }
        }
        catch (SQLException e) {
            log.warn("DB query node on {} failed: {}", target, e.getMessage());
            return NodeOutcome.failed(request, null,
                    "[" + e.getSQLState() + "/" + e.getErrorCode() + "] " + e.getMessage(), target);
        }
        catch (Exception e) {
            log.warn("DB query node on {} failed: {}", target, e.getMessage());
            return NodeOutcome.failed(request, null, e.getMessage(), target);
        }
    }

    /**
     * Renders the result as a fixed-width table so the response pane in the UI is readable
     * without the frontend having to know anything about column types.
     */
    private String renderResultSet(ResultSet resultSet) throws SQLException {
        if (resultSet == null) return "no result set";

        ResultSetMetaData meta = resultSet.getMetaData();
        int columnCount = meta.getColumnCount();
        int maxRows = props.getExecution().getDbQueryMaxRows();

        List<String> headers = new ArrayList<>(columnCount);
        for (int c = 1; c <= columnCount; c++) headers.add(meta.getColumnLabel(c));

        List<List<String>> rows = new ArrayList<>();
        int total = 0;
        while (resultSet.next()) {
            total++;
            if (rows.size() >= maxRows) continue;
            List<String> row = new ArrayList<>(columnCount);
            for (int c = 1; c <= columnCount; c++) {
                Object value = resultSet.getObject(c);
                row.add(value == null ? "NULL" : String.valueOf(value));
            }
            rows.add(row);
        }

        if (total == 0) return "0 rows\n\n" + String.join(" | ", headers);

        int[] widths = new int[columnCount];
        for (int c = 0; c < columnCount; c++) widths[c] = headers.get(c).length();
        for (List<String> row : rows) {
            for (int c = 0; c < columnCount; c++) widths[c] = Math.max(widths[c], row.get(c).length());
        }

        StringBuilder out = new StringBuilder(total + " row(s)");
        if (total > rows.size()) out.append(" (showing first ").append(rows.size()).append(")");
        out.append("\n\n");
        appendRow(out, headers, widths);
        for (int c = 0; c < columnCount; c++) out.append("-".repeat(widths[c] + 2)).append(c == columnCount - 1 ? "" : "+");
        out.append('\n');
        for (List<String> row : rows) appendRow(out, row, widths);
        return out.toString();
    }

    private void appendRow(StringBuilder out, List<String> cells, int[] widths) {
        for (int c = 0; c < cells.size(); c++) {
            out.append(' ').append(pad(cells.get(c), widths[c])).append(' ');
            if (c < cells.size() - 1) out.append('|');
        }
        out.append('\n');
    }

    private String pad(String value, int width) {
        return value.length() >= width ? value : value + " ".repeat(width - value.length());
    }
}
