package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.exception.JenkinsTokenException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;


/**
 * One user's Jenkins identity for the duration of a call: their sign-in email as the Jenkins
 * username, and their decrypted API token. Never logged and never persisted in this form.
 */
public record JenkinsCredentials(String username, String token) {

    public HttpHeaders authHeaders() {
        HttpHeaders headers = new HttpHeaders();
        String creds = username + ":" + token;
        headers.set("Authorization",
                "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8)));
        return headers;
    }

    /**
     * Jenkins answers 401 for a wrong, revoked or expired API token. 403 is deliberately not
     * included: that is a valid token whose user lacks a permission, which a new token won't fix.
     */
    public static boolean isRejection(Exception e) {
        return e instanceof RestClientResponseException response && response.getStatusCode().value() == 401;
    }

    public JenkinsTokenException rejected() {
        return new JenkinsTokenException(JenkinsTokenException.Reason.JENKINS_TOKEN_INVALID, username,
                "Jenkins rejected the API token saved for " + username + " (HTTP 401). Update it and try again.");
    }

    @Override
    public String toString() {
        // Records print every component by default; keep the token out of any log line.
        return "JenkinsCredentials[username=" + username + "]";
    }
}
