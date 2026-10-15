# Scorpio NGSI-LD broker, All-in-One runner with Kafka, built from source.
# The project publishes this variant only for linux/amd64. Building it here makes the dev environment
# run natively on arm64 (Apple Silicon) as well.
# Pinned to the commit of the 6.0.1 release.
FROM maven:3.9-eclipse-temurin-21 AS build
ARG SCORPIO_COMMIT=59675831de0ce7a6ee91ff20efd25a8e6581e7a9
# Proxy settings for Maven, if needed (e.g. -Dhttps.proxyHost=... -Dhttps.proxyPort=...).
ARG MAVEN_OPTS=""
WORKDIR /src
RUN curl -fsSL "https://github.com/ScorpioBroker/ScorpioBroker/archive/${SCORPIO_COMMIT}.tar.gz" \
      | tar xz --strip-components=1
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q clean package -DskipTests -Pkafka -Dkafka -Dquarkus.profile=kafka -pl AllInOneRunner -am

FROM eclipse-temurin:21-jre
WORKDIR /usr/src/scorpio
COPY --from=build /src/AllInOneRunner/target/quarkus-app ./
RUN useradd --system --uid 1001 scorpio && chown -R scorpio /usr/src/scorpio
USER scorpio
ENV QUARKUS_PROFILE=kafka
EXPOSE 9090
CMD ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "quarkus-run.jar"]
