package ai.msg.deploymentorchestrator.model.enums;

/** What a node actually does when it executes. */
public enum NodeType {

    /** Triggers a Jenkins job with build parameters and waits for the build to finish. */
    JENKINS_JOB,

    /** Runs an HTTP call expressed as a curl command line. */
    CURL,

    /** Runs a SQL statement against one of the configured hosts for the chosen engine. */
    DB_QUERY,

    /** Pauses the flow until a release manager resumes it (a gate inside a stage). */
    MANUAL_GATE
}
