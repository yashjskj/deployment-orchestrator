@Library('devops@master') _

javaBuildJar (
    "appName": "deployment-orchestrator",
    "ecsClusterName": "devops-qa-gov",
    "containerEnvironment": "qa-gov",
    "ecsClusterRegion": "us-east-2",
    "javaVersion": "23",
    "ecrRepoName": "deployment-orchestrator-backend",
    "serviceName": "deployment-orchestrator-backend",
    "dockerFilePath": "Dockerfile",
    "buildArgs": [
        "BASE_IMAGE": "945824236081.dkr.ecr.us-east-2.amazonaws.com/devops/eclipse-temurin/v23jdk:04082026"
    ]
)
