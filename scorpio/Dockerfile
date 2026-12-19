# The NGSI-LD broker of the platform: the all-in-one runner of Scorpio with Kafka, built from the
# pinned source of the 6.0.1 release (spec epic-295, Q22). The deployment runs this image, not the
# upstream image: the upstream project publishes the Kafka variant for linux/amd64 only, with a
# full JRE distribution and without a non-root user.
#
# Build context: this directory. The build downloads the source and applies the patches in
# patches/; nothing else is copied in.

# Java bytecode does not depend on the platform: build once on the build platform, and put the
# result into the runtime image of each target platform.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
ARG SCORPIO_COMMIT=59675831de0ce7a6ee91ff20efd25a8e6581e7a9
ARG SCORPIO_SHA256=f3317b06bb0604cbadff3fe7e4d00df62687f52a4dfd6429b2588da2dc223182
# Proxy settings for Maven, if needed (e.g. -Dhttps.proxyHost=... -Dhttps.proxyPort=...).
ARG MAVEN_OPTS=""
WORKDIR /src
RUN curl -fsSL -o /tmp/scorpio.tar.gz \
      "https://github.com/ScorpioBroker/ScorpioBroker/archive/${SCORPIO_COMMIT}.tar.gz" \
 && echo "${SCORPIO_SHA256}  /tmp/scorpio.tar.gz" | sha256sum -c - \
 && tar xzf /tmp/scorpio.tar.gz --strip-components=1 \
 && rm /tmp/scorpio.tar.gz
# Patches of the platform (patches/README.md). git apply fails when a patch does not fit the source.
COPY patches/ /patches/
RUN git apply --verbose /patches/*.patch
# Mirror of Maven Central, if needed (CI: Maven Central rate-limits the runner with 429).
# Empty (default): Maven Central directly.
ARG MAVEN_CENTRAL_MIRROR=""
# Only the tests of the patches run: the other tests of Scorpio need Quarkus Dev Services (Docker).
RUN --mount=type=cache,target=/root/.m2 \
    if [ -n "$MAVEN_CENTRAL_MIRROR" ]; then \
      printf '<settings><mirrors><mirror><id>central-mirror</id><url>%s</url><mirrorOf>central</mirrorOf></mirror></mirrors></settings>\n' \
        "$MAVEN_CENTRAL_MIRROR" > /tmp/mirror-settings.xml; \
      set -- -gs /tmp/mirror-settings.xml; \
    fi; \
    mvn -B -q "$@" clean package -Pkafka -Dkafka -Dquarkus.profile=kafka -pl AllInOneRunner -am \
      -Dtest='Civitas*Test' -Dsurefire.failIfNoSpecifiedTests=false

# Distroless: no shell, no package manager. The application files belong to root and are
# read-only for the runtime user; Scorpio writes only to /tmp (an emptyDir in the deployment).
FROM gcr.io/distroless/java21-debian13:nonroot@sha256:249e69f52732caa6fe4d316fbad209a624ca9652f9c3f61a0dfc91105bdee0e3
ARG SCORPIO_VERSION=6.0.1
LABEL org.opencontainers.image.title="scorpio" \
      org.opencontainers.image.description="Scorpio NGSI-LD broker (all-in-one runner, Kafka) for CIVITAS/CORE" \
      org.opencontainers.image.licenses="BSD-3-Clause" \
      org.opencontainers.image.version="${SCORPIO_VERSION}"
WORKDIR /app
COPY --from=build /src/AllInOneRunner/target/quarkus-app ./
# BSD-3-Clause: the copyright notice of Scorpio goes with the binaries.
COPY --from=build /src/LICENSE /usr/share/doc/scorpio/LICENSE
ENV QUARKUS_PROFILE=kafka
EXPOSE 9090
ENTRYPOINT ["/usr/bin/java", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/quarkus-run.jar"]
