# Model Forge Admin UI — registry console (Wicket + Spring Boot).
# Runs the pre-built fat JAR against portal-backend's database (the model_forge schema).
# portal-backend does not write to the registry yet, so on a fresh stack that registry is empty
# and shows only what you create through these pages. Started by dev-environment/start-portal-dev.sh
# as the "model-forge-admin-ui" service in dev-environment/apps/docker-compose.yml.
# Temurin 25.0.5.1 or later fixes CVE-2026-114938; change tag and digest together.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

LABEL maintainer="CIVITAS/CORE Team"
LABEL description="CIVITAS/CORE Model Forge Admin UI - registry console"
LABEL civitas=true

WORKDIR /app

ENV TZ=Europe/Berlin
RUN apk add --no-cache curl tzdata

# Pre-built Spring Boot fat JAR (mvn package -> spring-boot repackage). repackage renames the
# thin jar to *.jar.original, so this glob matches only the fat jar. The version tail is not
# constrained further: ${revision} makes it a branch suffix (-dev locally, -MR-<iid>-SNAPSHOT in
# CI), and a glob that assumed a digit or SNAPSHOT would stop matching.
COPY target/core-model-forge-admin-ui-*.jar ./app.jar

RUN addgroup -g 1001 -S spring && \
    adduser -u 1001 -S spring -G spring && \
    chown -R spring:spring /app
USER spring

# SERVER_PORT (not PORT) is the name Spring binds to server.port; it matches the
# application.yml default so a plain `docker run` listens where the healthcheck probes.
ENV SERVER_PORT=8092
EXPOSE $SERVER_PORT

# --add-opens java.base/java.io: Wicket's DEVELOPMENT-mode CheckingObjectOutputStream reflects into
# JDK internals to pinpoint non-serializable page state; JPMS blocks that by default on Java 17+
# (mirrors the spring-boot-maven-plugin jvmArguments in this module's pom.xml).
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom --add-opens java.base/java.io=ALL-UNNAMED"

# No actuator on this module — probe the Wicket home page instead.
HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=5 \
    CMD curl -f "http://localhost:${SERVER_PORT}/" || exit 1

CMD ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
