package ai.msg.deploymentorchestrator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Deployment Orchestrator — designs release flows, executes them, and keeps the state of every
 * run so a release can be tracked, retried from its failed node, and rolled back.
 *
 * <h2>One service, no app types</h2>
 * The API and the execution engine run in the same process, so unlike npm-service there is no
 * spring profile to select and no application-&lt;profile&gt;.properties — all configuration is in
 * application.properties. It still scales horizontally, because claiming a run for execution is an
 * atomic conditional UPDATE: however many replicas are running, each release executes exactly once
 * (see FlowExecutionRepository#claimForExecution).
 *
 * Properties are pulled from the central config service at startup by msgai-config-client (an
 * {@code EnvironmentPostProcessor}); see start.sh for the {@code -Dconfig.host.url} /
 * {@code -Denv.*} system properties it reads. The bundled application-*.properties supply local
 * defaults, and whatever config returns is layered above them.
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
@ComponentScan(basePackages = "ai.msg.deploymentorchestrator")
@ConfigurationPropertiesScan(basePackages = "ai.msg.deploymentorchestrator.config")
public class DeploymentOrchestratorApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeploymentOrchestratorApplication.class, args);
    }
}
