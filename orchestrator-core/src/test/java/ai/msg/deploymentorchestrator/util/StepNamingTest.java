package ai.msg.deploymentorchestrator.util;

import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.enums.StageType;
import ai.msg.deploymentorchestrator.model.flow.CurlSpec;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.model.flow.JenkinsSpec;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


class StepNamingTest {

    @Test
    void neverSendsACurlCredentialToTheModel() {
        FlowNode node = new FlowNode();
        node.setType(NodeType.CURL);
        CurlSpec curl = new CurlSpec();
        curl.setCommand("curl -H 'Authorization: Bearer sk-live-123456' -u admin:hunter2 https://orders.internal/health");
        node.setCurl(curl);

        String prompt = StepNaming.describeNode(node, StageType.POST_DEPLOYMENT, "Step 1", null);

        assertFalse(prompt.contains("sk-live-123456"), prompt);
        assertFalse(prompt.contains("hunter2"), prompt);
        assertTrue(prompt.contains("orders.internal/health"), prompt);
        // "Step 1" is a placeholder and says nothing about the group, so it is left out.
        assertFalse(prompt.contains("Step 1"), prompt);
    }

    @Test
    void neverSendsASensitiveJenkinsParameterToTheModel() {
        FlowNode node = new FlowNode();
        node.setType(NodeType.JENKINS_JOB);
        JenkinsSpec jenkins = new JenkinsSpec();
        jenkins.setJobName("config-update");
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("ServiceName", "checkout-service");
        parameters.put("DB_PASSWORD", "s3cret-value");
        jenkins.setParameters(parameters);
        node.setJenkins(jenkins);

        String prompt = StepNaming.describeNode(node, StageType.DEPLOYMENT, null, null);

        assertTrue(prompt.contains("checkout-service"), prompt);
        assertFalse(prompt.contains("s3cret-value"), prompt);
    }

    @Test
    void describesAGroupByItsStepsInOrder() {
        FlowNode first = new FlowNode();
        first.setType(NodeType.MANUAL_GATE);
        first.setName("Wait For QA Sign-off");
        FlowNode second = new FlowNode();
        second.setType(NodeType.JENKINS_JOB);
        second.setName("Deploy Checkout Service");

        String prompt = StepNaming.describeGroup(List.of(first, second), StageType.DEPLOYMENT, false, null);

        assertTrue(prompt.indexOf("Wait For QA Sign-off") < prompt.indexOf("Deploy Checkout Service"), prompt);
        assertTrue(prompt.contains("one after another"), prompt);
    }

    @Test
    void givesTheModelTheFlowAroundTheNode() {
        // Without the flow's environment and existing names the model repeats "in QA" everywhere
        // and invents its own abbreviations — the context is what makes the names consistent.
        FlowNode node = new FlowNode();
        node.setType(NodeType.MANUAL_GATE);
        StepNaming.FlowContext context = new StepNaming.FlowContext("NPM Release", "qa",
                List.of("NPM_BUILD"), List.of("Deploy NPM", "Update npm-kafka Config"));

        String prompt = StepNaming.describeNode(node, StageType.POST_DEPLOYMENT, null, context);

        assertTrue(prompt.contains("Flow environment: qa"), prompt);
        assertTrue(prompt.contains("Run metadata keys: NPM_BUILD"), prompt);
        assertTrue(prompt.contains("Other steps in this flow: Deploy NPM, Update npm-kafka Config"), prompt);
    }

    @Test
    void cleansUpWhatModelsAddDespiteBeingAskedNotTo() {
        assertEquals("Deploy Checkout Service", StepNaming.sanitize("\"Deploy Checkout Service.\""));
        assertEquals("Enable New Checkout Flag", StepNaming.sanitize("Name: Enable New Checkout Flag\nBecause it..."));
        assertEquals("Verify Orders Health", StepNaming.sanitize("**Verify   Orders Health**"));
        assertNull(StepNaming.sanitize("  \n \"\" "));
    }

    @Test
    void capsALongNameAtAWordBoundary() {
        String name = StepNaming.sanitize("Deploy The Checkout Service And The Payments Service And The Orders Service To Prod");
        assertTrue(name.length() <= StepNaming.MAX_NAME_CHARS, name);
        assertFalse(name.endsWith(" "), name);
        assertTrue("Deploy The Checkout Service And The Payments Service And The Orders Service To Prod".startsWith(name));
    }

    @Test
    void recognisesTheDefaultGroupName() {
        assertTrue(StepNaming.isPlaceholderGroupName("Step 3"));
        assertTrue(StepNaming.isPlaceholderGroupName(""));
        assertFalse(StepNaming.isPlaceholderGroupName("Step Up Capacity"));
    }
}
