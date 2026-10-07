package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.config.GithubConfig;
import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


/** Runs against the real bundled jenkins/job-params.json, so a broken edit to it fails here. */
class JobParamCatalogueTest {

    private static final String SECRETS_JOB = "config-manager-operation-execution-new";

    /** Stands in for GitHub: records what was listed and answers from a fixed folder map. */
    private static class FakeGithub extends GithubContentsClient {

        private final boolean configured;

        private final List<String> listed = new ArrayList<>();

        FakeGithub(boolean configured) {
            super(new GithubConfig());
            this.configured = configured;
        }

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public List<String> fileNames(String repo, String path) {
            listed.add(repo + ":" + path);
            if (path.contains("unreachable")) throw new IllegalStateException("GitHub answered HTTP 502");
            return path.endsWith("/ds-existing") ? List.of("ds-core-app", "ds-gateway-app") : List.of("other-app");
        }
    }

    private final FakeGithub github = new FakeGithub(true);

    private final JobParamCatalogue catalogue = new JobParamCatalogue(github);

    @Test
    void untouchedChoiceParametersFeedTheirDefaultDownstream() {
        // CLOUD defaults to its first choice, AWS — exactly what Jenkins would build with.
        Map<String, DynamicChoicesDto> choices = catalogue.choices(SECRETS_JOB, Map.of());
        assertEquals(List.of("us-east-1", "us-west-2", "ap-southeast-1", "eu-central-1"),
                choices.get("REGION").getChoices());
        // REGION is reactive and unpicked, so nothing below it is offered yet.
        assertEquals(List.of(), choices.get("ENV").getChoices());
        assertEquals(List.of(), choices.get("SECRET_NAME").getChoices());
    }

    @Test
    void choicesCascadeAsValuesArePicked() {
        Map<String, DynamicChoicesDto> choices =
                catalogue.choices(SECRETS_JOB, Map.of("REGION", "us-east-1", "ENV", "qainternal"));
        assertEquals(List.of("qa", "qainternal", "usprod"), choices.get("ENV").getChoices());
        assertEquals(List.of("qainternal-platform-configs", "qainternal-analytics-configs",
                "qainternal-ds-configs", "qainternal-devops-configs"), choices.get("SECRET_NAME").getChoices());
        assertEquals(List.of("REGION", "ENV", "CLOUD"), choices.get("SECRET_NAME").getReferencedParameters());
    }

    @Test
    void azureNarrowsTheRegionAndItsSecrets() {
        Map<String, DynamicChoicesDto> choices =
                catalogue.choices(SECRETS_JOB, Map.of("CLOUD", "AZURE", "REGION", "us-east-1"));
        assertEquals(List.of("us-east-1"), choices.get("REGION").getChoices());
        assertEquals(List.of(), choices.get("ENV").getChoices());
        assertEquals(4, choices.get("SECRET_NAME").getChoices().size());
        assertTrue(choices.get("SECRET_NAME").getChoices().get(0).startsWith("azus-"));
    }

    @Test
    void serviceNamesAreListedFromTheClustersGithubFolder() {
        DynamicChoicesDto serviceName = catalogue.choices("config-update", Map.of("ClusterName", "ds")).get("ServiceName");
        assertEquals(List.of("ds-core-app", "ds-gateway-app"), serviceName.getChoices());
        assertTrue(serviceName.isMultiSelect());
        assertNull(serviceName.getError());
        // The same folder loadConfigManagerServiceNamesFromGithub.groovy lists on Jenkins.
        assertEquals(List.of("msgai/devops:application_config_metadata/runtime_static_configs/ds-existing"),
                github.listed);
    }

    @Test
    void anUntouchedClusterNameListsItsDefaultClustersServices() {
        // ClusterName is a plain choice parameter, so Jenkins builds with its first choice, platform.
        catalogue.choices("config-update", Map.of());
        assertEquals(List.of("msgai/devops:application_config_metadata/runtime_static_configs/platform-existing"),
                github.listed);
    }

    @Test
    void withoutAGithubTokenServiceNameFallsBackToATextBoxAndSaysWhy() {
        JobParamCatalogue noToken = new JobParamCatalogue(new FakeGithub(false));
        List<JobParameterDto> parameters = noToken.parameters("config-update");
        JobParameterDto serviceName = parameters.stream()
                .filter(parameter -> parameter.getName().equals("ServiceName")).findFirst().orElseThrow();
        assertFalse(serviceName.isDynamic());
        assertNotNull(serviceName.getChoicesError());
        assertTrue(serviceName.getChoicesError().contains("GITHUB_TOKEN"));
        assertTrue(serviceName.getChoicesError().contains("comma-separated"));
    }

    @Test
    void aGithubFailureIsReportedNotThrown() {
        DynamicChoicesDto serviceName =
                catalogue.choices("config-update", Map.of("ClusterName", "unreachable")).get("ServiceName");
        assertEquals(List.of(), serviceName.getChoices());
        assertTrue(serviceName.getError().contains("HTTP 502"));
    }

    @Test
    void placeholdersFillFromValuesAndAnUnpickedOneMeansNothingToListYet() {
        assertEquals("a/ds-existing", JobParamCatalogue.fillPlaceholders("a/{ClusterName}-existing",
                Map.of("ClusterName", "ds")));
        assertNull(JobParamCatalogue.fillPlaceholders("a/{ClusterName}-existing", Map.of()));
    }

    @Test
    void parametersStandInForJenkinsWithTheSeedFormatMapped() {
        List<JobParameterDto> parameters = catalogue.parameters(SECRETS_JOB);
        assertEquals(List.of("CLOUD", "ACTION", "REGION", "ENV", "SECRET_NAME", "CMR_NUMBER", "JSON_STRING",
                "ROLLBACK_VERSION"), parameters.stream().map(JobParameterDto::getName).toList());

        JobParameterDto cloud = parameters.get(0);
        assertEquals("ChoiceParameterDefinition", cloud.getType());
        assertEquals("AWS", cloud.getDefaultValue());
        assertFalse(cloud.isDynamic());

        assertTrue(parameters.get(2).isDynamic());
        assertEquals("CMR-", parameters.get(5).getDefaultValue());
        assertEquals("TextParameterDefinition", parameters.get(6).getType());
    }

    @Test
    void enrichingLiveParametersKeepsJenkinsAsTheSourceOfTruth() {
        JobParameterDto liveRegion = JobParameterDto.builder()
                .name("REGION").type("CascadeChoiceParameter").choices(List.of()).build();
        JobParameterDto liveExtra = JobParameterDto.builder()
                .name("ADDED_IN_JENKINS").type("StringParameterDefinition").build();

        List<JobParameterDto> enriched = catalogue.enrich(SECRETS_JOB, List.of(liveRegion, liveExtra));

        assertEquals(2, enriched.size());
        assertTrue(enriched.get(0).isDynamic());
        assertEquals(4, enriched.get(0).getChoices().size());
        assertFalse(enriched.get(1).isDynamic());
    }

    @Test
    void anUnknownJobHasNoCatalogueEntry() {
        assertFalse(catalogue.covers("some-other-job"));
        assertEquals(Map.of(), catalogue.choices("some-other-job", Map.of("CLOUD", "AWS")));
    }
}
