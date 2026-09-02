package ai.msg.deploymentorchestrator.config;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * Pins how the engine host lists arrive, because two deployment paths depend on it.
 *
 * A .properties key is read literally by {@code @Value}; an environment variable is matched by
 * turning both the dots and the hyphen into underscores, which is why docker-compose sets
 * ORCHESTRATOR_DB_ENGINES_AURORA_MYSQL_HOSTS. Getting that name wrong fails silently — the engine
 * would simply offer no hosts — so it is asserted rather than assumed.
 */
class DbTargetConfigBindingTest {

    // A bare context has no conversion service, so String -> List would not split. Install the
    // one Spring Boot installs, otherwise this would test something the application never does.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(DbTargetConfig.class);

    @Test
    void commaSeparatedPropertyBecomesAHostList() {
        runner.withPropertyValues("orchestrator.db.engines.mysql.hosts=a.internal:3306,b.internal")
                .run(context -> assertEquals(List.of("a.internal:3306", "b.internal"),
                        context.getBean(DbTargetConfig.class).hostsFor(DbEngine.MYSQL)));
    }

    @Test
    void anAbsentPropertyLeavesTheEngineWithNoHosts() {
        runner.run(context -> assertEquals(List.of(),
                context.getBean(DbTargetConfig.class).hostsFor(DbEngine.POSTGRES)));
    }

    @Test
    void hyphenatedEngineKeyResolvesFromItsEnvironmentVariable() {
        runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new SystemEnvironmentPropertySource("test-env",
                                Map.of("ORCHESTRATOR_DB_ENGINES_AURORA_MYSQL_HOSTS",
                                       "aurora-a.internal:3306,aurora-b.internal"))))
                .run(context -> assertEquals(List.of("aurora-a.internal:3306", "aurora-b.internal"),
                        context.getBean(DbTargetConfig.class).hostsFor(DbEngine.AURORA_MYSQL)));
    }
}
