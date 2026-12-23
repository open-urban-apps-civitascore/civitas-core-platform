# Service gateway (spec specs/2649-service-gateway.md). Build the jar first:
#   cd service-gateway && mvn package -DskipTests        (profile "health" is the default)
# One stage only, as for config-adapter: the CI job build-service-gateway makes the jar, so the
# image gets no build tools (exception to the multi-stage rule, see README).
# Pinned: eclipse-temurin:25-jre-alpine, the same base as config-adapter. Update the digest with it.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

LABEL maintainer="CIVITAS/CORE"
LABEL description="CIVITAS/CORE service gateway"
LABEL civitas=true

WORKDIR /civitas

# No package manager in the runtime image (container image guidelines).
RUN addgroup -g 1001 -S civitas && \
    adduser -u 1001 -S civitas -G civitas && \
    apk --purge del apk-tools && \
    rm -rf /etc/apk /lib/apk /var/cache/apk

COPY --chown=1001:1001 service-gateway-application/target/service-gateway.jar ./service-gateway.jar
USER civitas

# 8080: module routes for APISIX and /health. 8081: probes and metrics, no APISIX route.
EXPOSE 8080 8081

# Probes come from Kubernetes (management port 8081), so the image needs no curl and no HEALTHCHECK.
# ExitOnOutOfMemoryError: a pod whose heap is full stops, so that Kubernetes restarts it
# (liveness alone cannot see a hanging application port; spec 2649, accepted risk X5-1).
# The java launcher reads JDK_JAVA_OPTIONS itself, so the entrypoint needs no shell.
ENV JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "-jar", "/civitas/service-gateway.jar"]
