package ai.msg.deploymentorchestrator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JenkinsJobPathTest {

    @Test
    void aPlainJobNameIsOnePathSegment() {
        assertEquals("api-gateway-deploy-pipeline-kubernetes",
                JenkinsService.encodeJobPath("api-gateway-deploy-pipeline-kubernetes"));
    }

    @Test
    void aFolderedJobKeepsItsJobSeparators() {
        // Jenkins addresses nesting as /job/a/job/b; collapsing that to /job/a/b would 404.
        assertEquals("platform/job/api-gateway", JenkinsService.encodeJobPath("platform/api-gateway"));
    }

    @Test
    void segmentsAreEncodedSoASpaceInAJobNameStillResolves() {
        assertEquals("my%20job", JenkinsService.encodeJobPath("my job"));
    }

    @Test
    void toleratesStrayAndTrailingSlashes() {
        assertEquals("a/job/b", JenkinsService.encodeJobPath("/a//b/"));
        assertEquals("", JenkinsService.encodeJobPath(null));
    }
}
