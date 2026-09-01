# Backend image. Base, layout, tini entrypoint and the RDS CA import all follow npm-service's
# Dockerfile — same private eclipse-temurin JDK 23 base, same /apps/<service>/{bin,lib} layout,
# same unprivileged `devops` user.
ARG BASE_IMAGE=817265962114.dkr.ecr.us-east-1.amazonaws.com/devops/eclipse-temurin/v23jdk:latest

FROM ${BASE_IMAGE}

ENV PROJECTNAME="deployment-orchestrator"
ENV JAR_FILE="orchestrator-application-1.0-SNAPSHOT-exec.jar"
ENV TINI_VERSION v0.19.0
ENV USER="devops"

RUN adduser -D -g '' ${USER} \
  && mkdir /App \
  && apk upgrade --no-cache \
    binutils \
    gnupg \
    gnutls \
    libcrypto3 \
    libssl3 \
    openssl \
    libexpat \
    libpng \
    musl \
    musl-utils \
    p11-kit \
    p11-kit-trust \
    sqlite-libs \
    zlib

# curl is a runtime dependency here, not just a build tool: CURL nodes execute the curl binary.
RUN apk add --no-cache curl

COPY /orchestrator-application/target/${JAR_FILE} /apps/${PROJECTNAME}/lib/service.jar
COPY start.sh /apps/${PROJECTNAME}/bin/start.sh

RUN chown -R ${USER}:${USER} /apps \
  && chown -R ${USER}:${USER} /App \
  && chmod +x /apps/$PROJECTNAME/bin/start.sh \
  && apk add --update tini

# Amazon RDS CA bundle into the JVM truststore, so TLS to the devops Aurora state database and to
# any Aurora/RDS host a DB_QUERY node targets verifies instead of needing verification turned off.
RUN apk add --no-cache --virtual .rds-ca-deps curl ca-certificates \
  && curl -fsS https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem -o /tmp/rds-bundle.pem \
  && awk 'BEGIN{n=0} /-----BEGIN CERTIFICATE-----/{n++} {print > ("/tmp/rdsca-" n ".pem")}' /tmp/rds-bundle.pem \
  && for f in /tmp/rdsca-[0-9]*.pem; do \
       keytool -importcert -noprompt -alias "$(basename "$f" .pem)" -file "$f" -cacerts -storepass changeit || true; \
     done \
  && test "$(keytool -list -cacerts -storepass changeit | grep -c '^rdsca-')" -ge 50 \
  && rm -f /tmp/rds-bundle.pem /tmp/rdsca-*.pem \
  && apk del .rds-ca-deps

USER ${USER}

ENTRYPOINT [ "tini","--","/apps/deployment-orchestrator/bin/start.sh"]
