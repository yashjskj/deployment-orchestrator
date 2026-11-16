package ai.msg.deploymentorchestrator.helpers;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;


class JenkinsTriggerUriTest {

    private static final String JOB = "https://jenkins.example/job/config-manager-operation-execution-new";

    @Test
    void noParametersIsAPlainBuild() {
        assertEquals(URI.create(JOB + "/build"), JenkinsBuildService.triggerUri(JOB, Map.of()));
    }

    @Test
    void aJsonValueSurvivesTheRoundTrip() {
        URI uri = JenkinsBuildService.triggerUri(JOB, Map.of("CONFIG", "{\"test\":1}"));

        assertEquals("CONFIG=%7B%22test%22%3A1%7D", uri.getRawQuery());
        assertEquals("{\"test\":1}", decodedParam(uri, "CONFIG"));
    }

    @Test
    void plusAndAmpersandAreNotReadAsSpaceAndSeparator() {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("EXPR", "a+b&c=d");
        parameters.put("EMPTY", null);
        URI uri = JenkinsBuildService.triggerUri(JOB, parameters);

        assertEquals("EXPR=a%2Bb%26c%3Dd&EMPTY=", uri.getRawQuery());
    }

    @Test
    void restTemplateSendsAJsonParameterWithoutTreatingItAsATemplate() {
        // The original failure: "Not enough variable values available to expand '"test"'".
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(queryParam("CONFIG", "%7B%22test%22%3A1%7D"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        restTemplate.exchange(JenkinsBuildService.triggerUri(JOB, Map.of("CONFIG", "{\"test\":1}")),
                HttpMethod.POST, HttpEntity.EMPTY, Void.class);

        server.verify();
    }

    @Test
    void nothingIsSubmittedOnPlainBuildIsRecognisedAsAParameterizedJob() {
        // Real body from generic_seed_job when every parameter was left blank.
        HttpClientErrorException nothingSubmitted = badRequest(
                "{\"servlet\":\"Stapler\",\"message\":\"Nothing is submitted\",\"status\":\"400\"}");

        assertTrue(JenkinsBuildService.isParameterizedJobRejectingPlainBuild(
                URI.create(JOB + "/build"), nothingSubmitted));
        assertFalse(JenkinsBuildService.isParameterizedJobRejectingPlainBuild(
                URI.create(JOB + "/buildWithParameters"), nothingSubmitted));
        assertFalse(JenkinsBuildService.isParameterizedJobRejectingPlainBuild(
                URI.create(JOB + "/build"), badRequest("some other problem")));
    }

    private static HttpClientErrorException badRequest(String body) {
        return HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", new HttpHeaders(),
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    /** Decoded the way Jenkins (a servlet container) will decode it. */
    private static String decodedParam(URI uri, String name) {
        String raw = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst(name);
        return URLDecoder.decode(raw, StandardCharsets.UTF_8);
    }
}
