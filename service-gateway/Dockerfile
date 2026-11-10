# Service gateway (spec specs/2649-service-gateway.md). Build the jar first:
#   cd service-gateway && mvn package -DskipTests        (profile "health" is the default)
# Pinned: eclipse-temurin:25-jre-alpine, the same base as config-adapter. Update the digest with it.
FROM eclipse-temurin:25.0.5_8-jre-alpine-3.24@sha256:56f273059de6b13a6b49fe0ded691ed2d0399bbee76156a8f2d385f7524a3d43

LABEL maintainer="CIVITAS/CORE"
LABEL description="CIVITAS/CORE service gateway"
LABEL civitas=true

WORKDIR /civitas

COPY service-gateway-application/target/service-gateway.jar ./service-gateway.jar

RUN addgroup -g 1001 -S civitas && \
    adduser -u 1001 -S civitas -G civitas && \
    chown -R civitas:civitas /civitas
USER civitas

# 8080: module routes for APISIX and /health. 8081: probes and metrics, no APISIX route.
EXPOSE 8080 8081

# Probes come from Kubernetes (management port 8081), so the image needs no curl and no HEALTHCHECK.
# ExitOnOutOfMemoryError: a pod whose heap is full stops, so that Kubernetes restarts it
# (liveness alone cannot see a hanging application port; spec 2649, accepted risk X5-1).
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /civitas/service-gateway.jar"]
