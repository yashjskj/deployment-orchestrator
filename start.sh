#!/bin/sh

# Same contract as npm-service's start.sh: msgai-config-client reads these as SYSTEM properties, so
# they have to be passed with -D rather than left in the environment.
#
# There is no APP_TYPE / spring profile here. npm-service needs one because it ships seven app
# types out of one jar and each needs its own application-<profile>.properties; this service ships
# one, so all of its configuration is in application.properties and a profile would select nothing.
# CONFIG_SERVICE_NAME is what the config service keys on and is still required.
#
# An APP_TYPE in the environment is still honoured, so a helm chart that sets one out of habit is
# harmless and a second app type can be added later without touching this file.

serviceName="deployment-orchestrator"
configServiceName=${CONFIG_SERVICE_NAME}
region=${REGION}
env=${APP_ENV}
configHost=${CONFIG_HOST}

if [ -n "${APP_TYPE}" ]; then
  profileArg="-Dspring.profiles.active=${APP_TYPE}"
  echo "Starting ${serviceName} in ${env} environment (profile ${APP_TYPE})"
else
  profileArg=""
  echo "Starting ${serviceName} in ${env} environment"
fi

exec java -jar \
      -Xmx${XMX_VALUE} \
      -Xms${XMS_VALUE} \
      -XX:+UseG1GC \
      ${profileArg} \
      -Dconfig.host.url=${configHost} \
      -Denv.serviceName=${configServiceName} \
      -Denv.region=${region} \
      -Denv=${env} \
      /apps/deployment-orchestrator/lib/service.jar
