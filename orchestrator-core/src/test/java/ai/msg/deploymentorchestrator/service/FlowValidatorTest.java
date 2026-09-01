package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import ai.msg.deploymentorchestrator.model.enums.ExecutionMode;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.CurlSpec;
import ai.msg.deploymentorchestrator.model.flow.DbQuerySpec;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The validator is where a mistake gets caught while somebody is editing rather than halfway
 * through a release, and where node ids — the keys retries depend on — are guaranteed to exist.
 */
class FlowValidatorTest {

    private FlowValidator validator;

    @BeforeEach
    void setUp() {
        OrchestratorProperties props = new OrchestratorProperties();
        OrchestratorProperties.EngineTargets mysql = new OrchestratorProperties.EngineTargets();
        mysql.setHosts(List.of("db.internal:3306"));
        props.getDb().setEngines(Map.of("mysql", mysql));
        validator = new FlowValidator(new DbTargetService(props));
    }

    @Test
    void assignsIdsAndNamesToAnythingTheDesignerLeftBlank() {
        FlowNode node = new FlowNode();
        node.setType(NodeType.CURL);
        node.setCurl(curl("curl https://host"));

        FlowDefinition definition = definitionOf(node);
        // Deliberately blank: the group has no id/name/mode and the node has no id/name.
        validator.validateAndNormalize(definition);

        NodeGroup group = definition.getStages().get(0).getGroups().get(0);
        assertNotNull(group.getId());
        assertEquals("Step 1", group.getName());
        assertEquals(ExecutionMode.SEQUENTIAL, group.getMode());
        // A node id is what node_execution rows are keyed on, so a retry cannot work without one.
        assertNotNull(node.getId());
        assertTrue(!node.getName().isBlank());
    }

    @Test
    void rejectsAQueryNodePointedAtAnUnconfiguredHost() {
        FlowNode node = new FlowNode();
        node.setName("sneaky");
        node.setType(NodeType.DB_QUERY);
        node.setDbQuery(query("prod.internal", "SELECT 1"));

        BadRequestException thrown = assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(node)));
        assertTrue(thrown.getMessage().contains("prod.internal"));
        assertTrue(thrown.getMessage().contains("not a configured host"));
    }

    @Test
    void acceptsAQueryNodeOnAConfiguredHost() {
        FlowNode node = new FlowNode();
        node.setName("ok");
        node.setType(NodeType.DB_QUERY);
        node.setDbQuery(query("db.internal:3306", "SELECT 1"));
        validator.validateAndNormalize(definitionOf(node));
    }

    @Test
    void rejectsACurlNodeThatIsNotCurl() {
        FlowNode node = new FlowNode();
        node.setName("shell");
        node.setType(NodeType.CURL);
        node.setCurl(curl("bash -c 'rm -rf /'"));

        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(node)))
                .getMessage().contains("must start with 'curl'"));
    }

    @Test
    void rejectsAJenkinsNodeWithNoJob() {
        FlowNode node = new FlowNode();
        node.setName("nojob");
        node.setType(NodeType.JENKINS_JOB);
        node.setJenkins(new JenkinsSpec());

        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(node)))
                .getMessage().contains("no job selected"));
    }

    @Test
    void rejectsDuplicateNodeIds() {
        // Two nodes sharing an id would collide on node_execution's (execution_id, node_id) key,
        // so one node's result would overwrite the other's.
        FlowNode first = new FlowNode();
        first.setId("same");
        first.setName("a");
        first.setType(NodeType.CURL);
        first.setCurl(curl("curl https://a"));

        FlowNode second = new FlowNode();
        second.setId("same");
        second.setName("b");
        second.setType(NodeType.CURL);
        second.setCurl(curl("curl https://b"));

        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(first, second)))
                .getMessage().contains("Duplicate node id"));
    }

    @Test
    void rejectsAManualGateAsARollbackAction() {
        // A gate as a rollback would park the rollback waiting for approval it can never get from
        // inside the run that is trying to undo a broken release.
        FlowNode gate = new FlowNode();
        gate.setName("gate rollback");
        gate.setType(NodeType.MANUAL_GATE);

        FlowNode node = new FlowNode();
        node.setName("deploy");
        node.setType(NodeType.CURL);
        node.setCurl(curl("curl https://host"));
        node.setRollback(gate);

        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(node)))
                .getMessage().contains("stall the rollback"));
    }

    @Test
    void validatesRollbackActionsToo() {
        FlowNode rollback = new FlowNode();
        rollback.setName("undo");
        rollback.setType(NodeType.DB_QUERY);
        rollback.setDbQuery(query("unknown.internal", "DELETE FROM t"));

        FlowNode node = new FlowNode();
        node.setName("deploy");
        node.setType(NodeType.CURL);
        node.setCurl(curl("curl https://host"));
        node.setRollback(rollback);

        // A rollback nobody validated is one that fails exactly when it is needed most.
        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(definitionOf(node)))
                .getMessage().contains("unknown.internal"));
    }

    @Test
    void rejectsAFlowWithNoNodes() {
        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateAndNormalize(new FlowDefinition()))
                .getMessage().contains("at least one node"));
    }

    @Test
    void singleNodeValidationAppliesTheSameRulesAsAFullSave() {
        // A node repaired mid-release goes through this path, and an operator fixing something
        // under pressure is exactly who must not be able to reach an unsanctioned host.
        FlowNode node = new FlowNode();
        node.setName("hotfix");
        node.setType(NodeType.DB_QUERY);
        node.setDbQuery(query("prod.internal", "DELETE FROM orders"));

        assertTrue(assertThrows(BadRequestException.class,
                () -> validator.validateSingleNode(node, StageType.POST_DEPLOYMENT, "Verify"))
                .getMessage().contains("not a configured host"));
    }

    @Test
    void singleNodeValidationNormalisesAndAcceptsAGoodNode() {
        FlowNode node = new FlowNode();
        node.setType(NodeType.CURL);
        node.setCurl(curl("curl https://host/reload"));

        validator.validateSingleNode(node, StageType.DEPLOYMENT, "Step 1");
        // The id matters: node_execution rows are keyed on it, so a repaired node without one
        // would lose its own history.
        assertNotNull(node.getId());
        assertTrue(!node.getName().isBlank());
    }

    @Test
    void singleNodeValidationRejectsNull() {
        assertThrows(BadRequestException.class,
                () -> validator.validateSingleNode(null, StageType.DEPLOYMENT, "Step 1"));
    }

    private FlowDefinition definitionOf(FlowNode... nodes) {
        NodeGroup group = new NodeGroup();
        group.setNodes(new ArrayList<>(List.of(nodes)));

        FlowStage stage = new FlowStage();
        stage.setStage(StageType.DEPLOYMENT);
        stage.setGroups(new ArrayList<>(List.of(group)));

        FlowDefinition definition = new FlowDefinition();
        definition.setStages(new ArrayList<>(List.of(stage)));
        return definition;
    }

    private CurlSpec curl(String command) {
        CurlSpec spec = new CurlSpec();
        spec.setCommand(command);
        return spec;
    }

    private DbQuerySpec query(String host, String sql) {
        DbQuerySpec spec = new DbQuerySpec();
        spec.setEngine(DbEngine.MYSQL);
        spec.setHost(host);
        spec.setQuery(sql);
        return spec;
    }
}
