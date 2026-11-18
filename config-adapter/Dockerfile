# Pinned: eclipse-temurin:25-jre-alpine (2026-10-29), Alpine 3.24.3. Update digest on base image updates.
FROM eclipse-temurin:25.0.5_8-jre-alpine-3.24@sha256:e1898fd6a11fc965a994d8ace186fd3585aeb636cf8f05f47a723fcfee0b0918

LABEL maintainer="CIVITAS/Interfaces Team"
LABEL description="CIVITAS/CORE Configuration Adapter"
LABEL civitas=true

WORKDIR /civitas

ENV TZ=Europe/Berlin
# gcompat: snappy-java ships a glibc-linked native library; without the shim the Kafka
# consumer cannot read snappy-compressed messages on this musl-based image
RUN apk add --no-cache "curl~8" tzdata "gcompat~1"

COPY config-adapter-application/target/config-adapter-application-*.jar ./config-adapter.jar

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
