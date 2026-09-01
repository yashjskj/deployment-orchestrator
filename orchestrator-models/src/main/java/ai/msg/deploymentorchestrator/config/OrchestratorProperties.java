package ai.msg.deploymentorchestrator.config;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Binds the {@code orchestrator.*} tree.
 *
 * Values come from the bundled {@code application-<profile>.properties} and are then overridden
 * by whatever the central config service returns — msgai-config-client installs its payload as a
 * property source that sits *above* the bundled files (see start.sh for the system properties it
 * reads). So nothing secret needs to be committed: Jenkins tokens, the shared DB credential and
 * the JWT signing secret all arrive from config at startup.
 */
@Getter
@ConfigurationProperties(prefix = "orchestrator")
public class OrchestratorProperties {

    private final Jenkins jenkins = new Jenkins();

    private final Db db = new Db();

    private final Execution execution = new Execution();

    private final Auth auth = new Auth();

    @Getter
    @Setter
    public static class Jenkins {

        private String url = "https://jenkins.internal.netomi.com";

        private String user = "";

        private String token = "";

        /**
         * Only jobs whose name matches are offered in the designer. The default keeps every job;
         * narrow it (e.g. {@code .*-deploy-pipeline-kubernetes}) to declutter a busy Jenkins.
         */
        private String jobFilterRegex = ".*";

        public boolean hasAuth() {
            return user != null && !user.isBlank() && token != null && !token.isBlank();
        }

        public String baseUrl() {
            return url == null ? "" : url.replaceAll("/+$", "");
        }
    }

    /**
     * Query targets for DB_QUERY nodes. One credential pair is used for every host of every
     * engine — create the same username/password on each host, as intended.
     */
    @Getter
    @Setter
    public static class Db {

        private String username = "";

        private String password = "";

        /**
         * engine -> reachable hosts, e.g.
         * {@code orchestrator.db.engines.aurora-mysql.hosts=aurora-devops.internal:3306,aurora-qa.internal}
         *
         * Keys are matched leniently (aurora-mysql / AURORA_MYSQL / auroramysql all resolve).
         */
        private Map<String, EngineTargets> engines = new LinkedHashMap<>();

        /** Hosts configured for an engine, or an empty list when the engine is not configured. */
        public List<String> hostsFor(DbEngine engine) {
            if (engine == null || engines == null) return List.of();
            for (Map.Entry<String, EngineTargets> entry : engines.entrySet()) {
                if (normalize(entry.getKey()).equals(normalize(engine.name()))) {
                    List<String> hosts = entry.getValue() == null ? null : entry.getValue().getHosts();
                    return hosts == null ? List.of() : hosts.stream().map(String::trim).filter(h -> !h.isBlank()).toList();
                }
            }
            return List.of();
        }

        private static String normalize(String raw) {
            return raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        }
    }

    @Getter
    @Setter
    public static class EngineTargets {

        private List<String> hosts = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class Execution {

        /** Concurrently running executions this instance will drive. */
        private int flowPoolSize = 4;

        /** Upper bound on nodes executing at once across all running executions. */
        private int nodePoolSize = 16;

        private long jenkinsPollIntervalMs = 3000;

        private int jenkinsBuildTimeoutMinutes = 45;

        private int curlTimeoutSeconds = 60;

        private int dbQueryTimeoutSeconds = 60;

        /** Rows of a SELECT captured into the node response shown in the UI. */
        private int dbQueryMaxRows = 200;

        /** Hard cap on a captured response body / console tail, in characters. */
        private int maxResponseChars = 20000;

        /**
         * How often to sweep for APPROVED executions nobody has claimed.
         *
         * An approval starts its run directly, so this is a safety net rather than the main path:
         * it collects runs whose approving instance died before it could start them, and runs
         * approved against a replica that then went away.
         */
        private long queuePollIntervalMs = 5000;

        /** Executions older than this are deleted by the retention sweep. */
        private int historyRetentionDays = 90;

        private long retentionSweepIntervalMs = 3600000;
    }

    @Getter
    @Setter
    public static class Auth {

        private final Google google = new Google();

        private final Jwt jwt = new Jwt();

        /**
         * Google accounts must belong to one of these domains *and* have a row in
         * {@code app_user}. Blank disables the domain check and leaves the DB list as the only gate.
         */
        private List<String> allowedDomains = new ArrayList<>(List.of("netomi.com"));

        /**
         * Emails seeded as RELEASE_MANAGER on first startup if {@code app_user} is empty —
         * otherwise nobody could log in to grant anyone else access.
         */
        private List<String> bootstrapReleaseManagers = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class Google {

        /** OAuth 2.0 Web client id; the browser and the backend must agree on it. */
        private String clientId = "";
    }

    @Getter
    @Setter
    public static class Jwt {

        /** HS256 signing key. Must be at least 32 bytes; supply a real one from config. */
        private String secret = "";

        private int ttlMinutes = 720;

        private String issuer = "deployment-orchestrator";

        public boolean hasUsableSecret() {
            return secret != null && secret.getBytes(StandardCharsets.UTF_8).length >= 32;
        }
    }
}
