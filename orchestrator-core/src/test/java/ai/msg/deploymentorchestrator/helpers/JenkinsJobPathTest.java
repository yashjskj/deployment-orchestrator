package ai.msg.deploymentorchestrator.helpers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


class JenkinsJobPathTest {

    @Test
    void aPlainJobNameIsOnePathSegment() {
        assertEquals("api-gateway-deploy-pipeline-kubernetes",
                JenkinsHelper.encodeJobPath("api-gateway-deploy-pipeline-kubernetes"));
    }

    @Test
    void aFolderedJobKeepsItsJobSeparators() {
        // Jenkins addresses nesting as /job/a/job/b; collapsing that to /job/a/b would 404.
        assertEquals("platform/job/api-gateway", JenkinsHelper.encodeJobPath("platform/api-gateway"));
    }

    @Test
    void segmentsAreEncodedSoASpaceInAJobNameStillResolves() {
        assertEquals("my%20job", JenkinsHelper.encodeJobPath("my job"));
    }

    @Test
    void toleratesStrayAndTrailingSlashes() {
        assertEquals("a/job/b", JenkinsHelper.encodeJobPath("/a//b/"));
        assertEquals("", JenkinsHelper.encodeJobPath(null));
    }
}
