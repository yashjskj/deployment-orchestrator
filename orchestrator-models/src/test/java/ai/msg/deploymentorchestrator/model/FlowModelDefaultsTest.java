package ai.msg.deploymentorchestrator.model;

import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.CurlSpec;
import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.FlowStage;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;
import ai.msg.deploymentorchestrator.model.flow.NodeGroup;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * These defaults are load-bearing and were silently wrong once already: Lombok's
 * {@code @Builder.Default} moves a field initializer into a builder helper, and Spring Boot 4's
 * Jackson binds through an all-args constructor when one exists — either alone is enough to turn
 * "default true" into false for any definition that does not spell the field out. The flow models
 * therefore have neither, and these tests are what keeps them that way.
 */
class FlowModelDefaultsTest {

    @Test
    void aNodeIsEnabledUnlessItSaysOtherwise() {
        assertTrue(new FlowNode().isEnabled());
    }

    @Test
    void aJenkinsNodeWaitsForItsBuildUnlessItSaysOtherwise() {
        assertTrue(new JenkinsSpec().isWaitForCompletion());
        assertEquals(0, new JenkinsSpec().getParameters().size());
    }

    @Test
    void aCurlNodeTreatsAnHttpErrorAsAFailureUnlessItSaysOtherwise() {
        assertTrue(new CurlSpec().isFailOnHttpError());
    }

    @Test
    void orderedStagesAlwaysReturnsAllThreeInExecutionOrder() {
        FlowDefinition definition = new FlowDefinition();
        FlowStage onlyPost = new FlowStage();
        onlyPost.setStage(StageType.POST_DEPLOYMENT);
        definition.setStages(List.of(onlyPost));

        List<FlowStage> ordered = definition.orderedStages();
        assertEquals(
                List.of(StageType.PRE_DEPLOYMENT, StageType.DEPLOYMENT, StageType.POST_DEPLOYMENT),
                ordered.stream().map(FlowStage::getStage).toList());
    }

    @Test
    void allNodesWalksEveryStageAndGroupInOrder() {
        FlowDefinition definition = new FlowDefinition();
        definition.setStages(List.of(
                stageWith(StageType.DEPLOYMENT, "b"),
                stageWith(StageType.PRE_DEPLOYMENT, "a")));

        // Declaration order in the JSON must not decide execution order — the stage does.
        assertEquals(List.of("a", "b"), definition.allNodes().stream().map(FlowNode::getId).toList());
    }

    private FlowStage stageWith(StageType type, String nodeId) {
        FlowNode node = new FlowNode();
        node.setId(nodeId);

        NodeGroup group = new NodeGroup();
        group.setNodes(List.of(node));

        FlowStage stage = new FlowStage();
        stage.setStage(type);
        stage.setGroups(List.of(group));
        return stage;
    }
}
