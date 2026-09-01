@Library('devops@master') _

// gov/knox build: us-east-2, with the base image from that region's registry.
javaBuildJar (
        "appName": "deployment-orchestrator",
        "ecsClusterName": "devops-qa-gov",
        "containerEnvironment": "qa-gov",
        "ecsClusterRegion": "us-east-2",
        "javaVersion": "23",
        "serviceNames": "orchestrator-rest",
        "dockerFilePath": "Dockerfile",
        "buildArgs": [
            "BASE_IMAGE": "945824236081.dkr.ecr.us-east-2.amazonaws.com/devops/eclipse-temurin/v23jdk:04082026"
        ]
)
