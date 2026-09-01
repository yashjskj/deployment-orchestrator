@Library('devops@master') _

// Same shared-library entry point npm-service uses. One app type, one deployable service: the API
// and the execution engine run in the same process.
java17BuildJarAndDockerImage (
        "devEcsClusterName": "devops-cluster-dev1",
        "serviceNames": "orchestrator-rest",
        "appName": "deployment-orchestrator",
        "kubeNamespace": "devops",
        "slaveImageTag": "817265962114.dkr.ecr.us-east-1.amazonaws.com/devops/java/v23:20251217"
)
