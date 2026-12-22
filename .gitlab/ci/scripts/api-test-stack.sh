# The API test stack (dev-environment/ci/docker-compose.api-test.yml) for CI jobs. Source this file;
# it defines functions and runs nothing but a check that the jars are there. The job needs a Docker
# daemon (.dind) and the docker CLI (.docker-cli).
#
#   . .gitlab/ci/scripts/api-test-stack.sh
#   api_test_up                 # build, start, wait, seed APISIX, the NiFi parameter context and
#                               # the FROST views for Trino
#   api_test_compose exec ...   # docker compose against the stack
#   api_test_collect_logs       # service logs into *-logs.txt, for the artifacts
#   api_test_down               # in after_script
#
# API_TEST_NGSILD=true adds the NGSI-LD services (docker-compose.api-test.ngsild.yml) with the
# Scorpio image of scorpio/ of this commit (api_test_scorpio_image).
#
# portal-backend, config-adapter and authz are built from the jars of this pipeline; the script
# stops when one is missing.

API_TEST_PROJECT=api-test
API_TEST_NETWORK=api-test-net
API_TEST_COMPOSE_FILES="-f dev-environment/ci/docker-compose.api-test.yml"

API_TEST_COMPOSE_FILES="$API_TEST_COMPOSE_FILES \
  -f dev-environment/ci/docker-compose.api-test.build-portal.yml \
  -f dev-environment/ci/docker-compose.api-test.build-ca.yml \
  -f dev-environment/ci/docker-compose.api-test.build-authz.yml"

if [ "${API_TEST_NGSILD:-false}" = "true" ]; then
  API_TEST_COMPOSE_FILES="$API_TEST_COMPOSE_FILES -f dev-environment/ci/docker-compose.api-test.ngsild.yml"
fi

# A missing jar is a failure and not a reason to fall back to the develop image: a fallback would
# let the API test pass against a component of another commit.
for pattern in portal-backend/target/*.jar \
               config-adapter/config-adapter-application/target/*.jar \
               authz/repository/target/*.jar; do
  # shellcheck disable=SC2086
  if ! ls $pattern >/dev/null 2>&1; then
    echo "Missing $pattern: the API test stack runs only the components of this pipeline" >&2
    exit 1
  fi
done

api_test_compose() {
  # shellcheck disable=SC2086
  docker compose -p "$API_TEST_PROJECT" $API_TEST_COMPOSE_FILES "$@"
}

# The Scorpio image depends only on the files of scorpio/ (pinned source, patches, base images by
# digest). It is kept in the registry under a hash of these files and built only when that tag is
# missing, so the stack never runs the Scorpio of another commit. Release images come from
# .gitlab/ci/scorpio.yml only.
api_test_scorpio_image() {
  SCORPIO_IMAGE="$CI_REGISTRY_IMAGE/scorpio-api-test:$(find scorpio -type f | LC_ALL=C sort | xargs sha256sum | sha256sum | cut -c1-40)"
  export SCORPIO_IMAGE
  if docker pull "$SCORPIO_IMAGE"; then
    echo "Scorpio image pulled: $SCORPIO_IMAGE"
  else
    echo "Scorpio image built: $SCORPIO_IMAGE"
    # MAVEN_CENTRAL_MIRROR (.gitlab-ci.yml): Maven Central rate-limits the runner (429).
    docker build --build-arg MAVEN_CENTRAL_MIRROR -t "$SCORPIO_IMAGE" scorpio && docker push "$SCORPIO_IMAGE" || return 1
  fi
}

api_test_up() {
  # Login to the registry in case any service still needs a pre-built image
  printf '%s' "$CI_REGISTRY_PASSWORD" | docker login -u "$CI_REGISTRY_USER" --password-stdin "$CI_REGISTRY"
  if [ "${API_TEST_NGSILD:-false}" = "true" ]; then
    api_test_scorpio_image || return 1
  fi
  # Start the full stack, which blocks until all services are healthy
  if ! api_test_compose up -d --build --wait --wait-timeout 600; then
    echo "--- Container health status ---"
    api_test_compose ps -a
    echo "--- Unhealthy container logs ---"
    for c in $(api_test_compose ps -a --format '{{.Name}}'); do
      STATUS=$(docker inspect --format='{{.State.Health.Status}}' "$c" 2>/dev/null)
      if [ "$STATUS" != "healthy" ] && [ -n "$STATUS" ]; then
        echo "=== $c ($STATUS) ==="
        docker logs "$c" --tail 50 2>&1
      fi
    done
    return 1
  fi
  # Seed APISIX routes (services, plugin config, portal-backend route)
  api_test_compose run --rm apisix-seed
  # Provision the NiFi parameter context the MQTT-TLS flows resolve their truststore password from
  api_test_compose run --rm nifi-parameter-contexts
  # Create the Trino reader role and the scoped views in the FROST database (FROST must be healthy)
  api_test_compose run --rm trino-frost-bootstrap
}

api_test_collect_logs() {
  services="portal-backend config-adapter connection-tester keycloak kafka apisix frost nifi wiremock superset trino"
  if [ "${API_TEST_NGSILD:-false}" = "true" ]; then
    services="$services scorpio ngsild-contexts"
  fi
  # The artifact holds the full log: the cause of a failed saga can lie far before the end of the
  # run. The job log shows the last 300 lines.
  for svc in $services; do
    api_test_compose logs --no-color "$svc" > "${svc}-logs.txt" 2>&1 || true
    echo "=== $svc logs (last 300 lines) ==="
    tail -n 300 "${svc}-logs.txt"
  done
}

api_test_down() {
  api_test_compose down -v 2>/dev/null || true
}
