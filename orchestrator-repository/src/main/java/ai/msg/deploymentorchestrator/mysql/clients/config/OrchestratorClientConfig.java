package ai.msg.deploymentorchestrator.mysql.clients.config;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

import java.io.Serializable;


/**
 * Datasource settings for the orchestrator state schema on devops Aurora, bound from the
 * properties central config injects at startup (see application-orchestrator-*.properties for
 * the bundled defaults).
 */
@Getter
@Configuration
@RequiredArgsConstructor
public class OrchestratorClientConfig implements Serializable {

    @Value("${spring.jpa.orchestrator.datasource.url}")
    private String orchestratorDatasourceUrl;

    @Value("${spring.jpa.orchestrator.datasource.user}")
    private String orchestratorDatasourceUser;

    @Value("${spring.jpa.orchestrator.datasource.password}")
    private String orchestratorDatasourcePass;

    @Value("${spring.jpa.orchestrator.max.pool.size}")
    private Integer orchestratorDatasourceMaxPoolSize;

    @Value("${spring.jpa.mysql.datasource.max.idle.time}")
    private Integer mysqlDatasourceMaxIdleTime;

    @Value("${spring.jpa.mysql.datasource.driver.class-name}")
    private String mysqlDatasourceDriverClassName;

    @Value("${spring.jpa.mysql.datasource.connection.timeout}")
    private Long mysqlDatasourceConnectionTimeout;

    @Value("${spring.jpa.mysql.datasource.connection.min.pool.size}")
    private Integer mysqlDatasourceConnectionMinPoolSize;

    @Value("${spring.jpa.mysql.datasource.connection.max.life.time}")
    private Long mysqlDatasourceMaxLifeTime;
}
