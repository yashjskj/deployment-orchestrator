@Library('devops@master') _

// The frontend is a separate image built by node, not maven, so it gets its own pipeline rather
// than being bolted onto the backend's.
//
// repoFolder is the kaniko build context and dockerFilePath is resolved relative to it
// (-f ${repoFolder}/${dockerFilePath}), which is why the path here is "Dockerfile" and not
// "frontend/Dockerfile".
nodeBuild (
        "appName": "deployment-orchestrator",
        "serviceName": "orchestrator-frontend",
        "ecrRepoName": "deployment-orchestrator-frontend",
        "kubeNamespace": "devops",
        "repoFolder": "frontend",
        "dockerFilePath": "Dockerfile",
        "devEcsClusterName": "devops-cluster-dev1",
        "ecsClusterName": "devops-cluster-dev"
)
