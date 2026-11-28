# Pinned: eclipse-temurin:25-jre-alpine (2026-10-29), Alpine 3.24.3. Update digest on base image updates.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

LABEL maintainer="CIVITAS/Interfaces Team"
LABEL description="CIVITAS/CORE Configuration Adapter"
LABEL civitas=true

WORKDIR /civitas

ENV TZ=Europe/Berlin
# gcompat: snappy-java ships a glibc-linked native library; without the shim the Kafka
# consumer cannot read snappy-compressed messages on this musl-based image
RUN apk add --no-cache "curl~8" tzdata "gcompat~1"

# Exactly one application jar must match: a stale jar of another version in target/ would otherwise
# be copied silently, and the image would run the wrong code.
COPY config-adapter-application/target/config-adapter-application-*.jar ./jars/
RUN set -e; \
    count=$(ls jars/config-adapter-application-*.jar | wc -l); \
    if [ "$count" -ne 1 ]; then \
      echo "expected exactly one config-adapter-application jar in target/, found $count" >&2; \
      ls jars >&2; exit 1; \
    fi; \
    mv jars/config-adapter-application-*.jar ./config-adapter.jar; \
    rmdir jars

RUN addgroup -g 1001 -S civitas && \
    adduser -u 1001 -S civitas -G civitas && \
    chown -R civitas:civitas /civitas
USER civitas

ENV PORT=8089
EXPOSE $PORT

# Health check with correct endpoint
HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:8089/health/ready || exit 1

ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

# Run the config adapter
CMD ["sh", "-c", "java $JAVA_OPTS -jar /civitas/config-adapter.jar"]
