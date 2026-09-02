package ai.msg.deploymentorchestrator.mysql.clients;

import ai.msg.deploymentorchestrator.mysql.clients.config.OrchestratorClientConfig;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository.FlowExecutionRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.RequiredArgsConstructor;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.Properties;


/**
 * Hand-rolled JPA stack for the orchestrator state schema — the same shape as npm-service's
 * per-schema clients (explicit HikariCP pool + LocalContainerEntityManagerFactoryBean +
 * JpaTransactionManager), so a second schema can be added later without either one hijacking
 * Boot's single auto-configured datasource.
 *
 * Note this pool is only for orchestrator *state*. The hosts a DB_QUERY node targets are opened
 * per statement by DbQueryNodeExecutor and are deliberately not pooled here — they are arbitrary
 * user-chosen targets, not this application's database.
 */
@Configuration
@EnableJpaRepositories(
        basePackageClasses = {FlowExecutionRepository.class},
        entityManagerFactoryRef = "orchestratorEntityManagerFactoryBean",
        transactionManagerRef = "orchestratorTransactionManager"
)
@EnableTransactionManagement
@RequiredArgsConstructor
public class OrchestratorClient {

    private final OrchestratorClientConfig orchestratorClientConfig;

    private Properties hibernateProperties() {
        Properties properties = new Properties();
        properties.put("hibernate.show_sql", Boolean.FALSE);
        properties.put("hibernate.format_sql", Boolean.TRUE);
        // Dialect is deliberately NOT set: Hibernate 7 warns (HHH90000025) when MySQLDialect is
        // named explicitly and detects it from the connection instead.
        properties.put("hibernate.hbm2ddl.auto", "none");
        return properties;
    }

    @Bean(name = "orchestratorDataSource")
    public DataSource dataSource() {
        HikariConfig hkc = new HikariConfig();
        hkc.setJdbcUrl(orchestratorClientConfig.getOrchestratorDatasourceUrl());
        hkc.setUsername(orchestratorClientConfig.getOrchestratorDatasourceUser());
        hkc.setPassword(orchestratorClientConfig.getOrchestratorDatasourcePass());
        hkc.setMaximumPoolSize(orchestratorClientConfig.getOrchestratorDatasourceMaxPoolSize());
        hkc.setIdleTimeout(orchestratorClientConfig.getMysqlDatasourceMaxIdleTime());
        hkc.setDriverClassName(orchestratorClientConfig.getMysqlDatasourceDriverClassName());
        hkc.setConnectionTimeout(orchestratorClientConfig.getMysqlDatasourceConnectionTimeout());
        hkc.setMinimumIdle(orchestratorClientConfig.getMysqlDatasourceConnectionMinPoolSize());
        hkc.setMaxLifetime(orchestratorClientConfig.getMysqlDatasourceMaxLifeTime());
        hkc.setConnectionTestQuery("SELECT 1");
        hkc.setPoolName("Pool: orchestrator");
        // Aurora fails over by moving the writer endpoint; validate and keepalive so a pooled
        // connection to the old writer is discarded rather than handed to a running release.
        hkc.setValidationTimeout(orchestratorClientConfig.getMysqlDatasourceConnectionTimeout() / 2);
        hkc.setKeepaliveTime(orchestratorClientConfig.getMysqlDatasourceMaxLifeTime() / 2);
        return new HikariDataSource(hkc);
    }

    @Bean(name = "orchestratorEntityManagerFactoryBean")
    public LocalContainerEntityManagerFactoryBean orchestratorEntityManagerFactoryBean() {
        LocalContainerEntityManagerFactoryBean bean = new LocalContainerEntityManagerFactoryBean();
        bean.setDataSource(dataSource());
        bean.setPersistenceProviderClass(HibernatePersistenceProvider.class);
        bean.setPackagesToScan(
                "ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities",
                "ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository");
        bean.setJpaProperties(hibernateProperties());
        return bean;
    }

    @Bean(name = "orchestratorTransactionManager")
    public PlatformTransactionManager transactionManager(
            @Qualifier("orchestratorEntityManagerFactoryBean") LocalContainerEntityManagerFactoryBean factoryBean) {
        JpaTransactionManager transactionManager = new JpaTransactionManager();
        transactionManager.setEntityManagerFactory(factoryBean.getObject());
        return transactionManager;
    }
}
