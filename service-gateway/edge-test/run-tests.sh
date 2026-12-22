#!/bin/bash
# Edge test of the service gateway: what reaches the gateway through APISIX (AC-3, AC-15, AC-16,
# AC-19, AC-24 of spec 2649). The echo services answer with the request they got; "env.ECHO_NAME" says which one answered.
set -uo pipefail

GW="http://apisix:9080"
HOST="api.edge.test"
KC="http://keycloak:8080/realms/edge/protocol/openid-connect/token"
FAILED=0
PASSED=0

pass() { echo "PASS  $1"; PASSED=$((PASSED + 1)); }
fail() { echo "FAIL  $1: $2"; FAILED=$((FAILED + 1)); }

token() {
  curl -s -X POST "$KC" -d grant_type=password -d "client_id=$1" -d username=edge-user \
    -d password=edge-test-password | jq -r .access_token
}

# call <path> [curl args...] -> sets STATUS and BODY
call() {
  local path=$1; shift
  local out
  out=$(curl -s -w '\n%{http_code}' -H "Host: $HOST" "$@" "$GW$path")
  STATUS=${out##*$'\n'}
  BODY=${out%$'\n'*}
}
echo_name() { echo "$BODY" | jq -r '.env.ECHO_NAME // "none"' 2>/dev/null || echo none; }
hdr() { echo "$BODY" | jq -r --arg h "$1" '.headers[$h] // ""' 2>/dev/null; }

FORGED_USER=$(printf '{"sub":"attacker","preferred_username":"attacker"}' | base64 | tr -d '\n')
VALID=$(token edge-client)
[ -n "$VALID" ] && [ "$VALID" != "null" ] || { echo "No token from Keycloak"; exit 1; }

# --- AC-15: the answer that the start loops of the deployment wait for ---
# Both loops (APISIX configuration Job, hook Job of the chart) count a request as started only when the
# gateway answers 404 with the problem type urn:civitas:error:not-found on /upstream-check.
for i in $(seq 1 30); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' http://gateway-real:8081/actuator/health/readiness)" = 200 ] && break
  sleep 2
done
REAL=$(curl -s -w '\n%{http_code}' http://gateway-real:8080/upstream-check)
if [ "${REAL##*$'\n'}" = 404 ] && echo "$REAL" | grep -q 'urn:civitas:error:not-found'; then
  pass "AC-15 the gateway answers /upstream-check as the start loops expect (404, urn:civitas:error:not-found)"
else fail "AC-15 answer of the gateway on /upstream-check" "status ${REAL##*$'\n'}"; fi
if [ "$(curl -s -o /dev/null -w '%{http_code}' http://gateway-real:8080/health)" = 200 ]; then
  pass "AC-15 the gateway answers its health endpoint with 200"
else fail "AC-15 health endpoint of the gateway" "not 200"; fi

# --- AC-15: the start path of the deployment, through APISIX to the real gateway ---
# The loop is a copy of the hook Job of the chart (civitas-core-deployment,
# components/service-gateway/charts/service-gateway/templates/upstream-check-job.yaml); keep them the same.
# health_count: the requests on /health that the gateway counted; empty when the scrape fails or has
# no series for /health (the direct request of the test above makes one).
health_count() {
  local metrics
  metrics=$(curl -sf --max-time 5 http://gateway-real:8081/actuator/prometheus) || return 0
  echo "$metrics" | awk '/^http_server_requests_seconds_count\{/ && /uri="\/health"/ {sum += $NF; n++} END {if (n > 0) print sum}'
}
APISIX_URL="$GW"
CHECK_HOST="service-gateway-real-check.edge.svc.cluster.local"
# No request on this route before the loop: the probes counted after it come from the checker that
# the loop started. Control: the count stays the same for more than one check interval (10 s) before
# the loop, so no checker probes the gateway yet. BASE is the count before the loop.
sleep 2
BASE=$(health_count)
sleep 12
if [ -n "$BASE" ] && [ "$(health_count)" = "$BASE" ]; then
  pass "AC-15 control: no probe on the real gateway before the loop of the hook Job"
else fail "AC-15 control before the hook loop" "the count went from $BASE to $(health_count) without a request on the route"; fi
BASE=$(health_count)
[ -n "$BASE" ] || fail "AC-15 base count" "the metrics of the gateway could not be read"
HOOK_OUT=$(
  STARTED=false
  for i in $(seq 1 25); do
    OUT=$(curl -s --max-time 5 -w '\n%{http_code}' -H "Host: ${CHECK_HOST}" "${APISIX_URL}/upstream-check") || OUT=""
    CODE=$(echo "${OUT}" | tail -n 1)
    if [ "${CODE}" = "404" ] && echo "${OUT}" | tr -d ' \t\r\n' | grep -F -q '"type":"urn:civitas:error:not-found"'; then
      STARTED=true
      break
    fi
    sleep 3
  done
  if [ "${STARTED}" = "true" ]; then
    for i in $(seq 1 10); do
      curl -s -o /dev/null --max-time 5 -H "Host: ${CHECK_HOST}" "${APISIX_URL}/upstream-check" || true
      sleep 1
    done
    echo "The gateway answered through APISIX; APISIX queued the health checker in the pods that got the requests"
  else
    echo "WARNING: the gateway did not answer through APISIX (last status ${CODE:-none}); the health check starts with a later request on the upstream object"
  fi
)
if echo "$HOOK_OUT" | grep -q "^The gateway answered through APISIX"; then
  pass "AC-15 the loop of the hook Job gets the answer of the real gateway through APISIX"
else fail "AC-15 hook loop through APISIX" "$HOOK_OUT"; fi
# Probes of APISIX on /health of the real gateway, counted by the gateway itself (Prometheus). No
# more requests on the route while waiting: only the loop of the hook Job starts the checker.
PROBES=$BASE
for i in $(seq 1 25); do
  PROBES=$(health_count)
  [ -n "$BASE" ] && [ -n "$PROBES" ] && [ "${PROBES%.*}" -gt "${BASE%.*}" ] && break
  sleep 2
done
if [ -n "$BASE" ] && [ -n "$PROBES" ] && [ "${PROBES%.*}" -gt "${BASE%.*}" ]; then
  pass "AC-15 after the loop of the hook Job alone, APISIX probes /health of the real gateway ($(( ${PROBES%.*} - ${BASE%.*} )) probes counted by the gateway)"
else fail "AC-15 probes on the real gateway after the hook loop" "the gateway counted no probe in 50 s (before: ${BASE%.*}, after: ${PROBES%.*})"; fi

# --- AC-15 (first, before any request on a module route) ---
# APISIX 3.19 queues the checker of an upstream object with a request on it and creates it in a
# timer, which can drop the entry; so the request is repeated until the checker has its node, as the
# configuration Job and the hook Job of the gateway do it. The control API lists an upstream with
# checks also without a checker, then with no nodes. A node in the control API does not prove that
# probes run; the proof is the count at the real gateway above.
# checker_status <upstream id>: the status of its node in the control API ("" = no checker yet).
checker_status() {
  curl -s http://apisix:9090/v1/healthcheck \
    | jq -r --arg id "$1" '[.[]? | select(.name == "/apisix/upstreams/" + $id) | .nodes[]?.status] | join(",")' 2>/dev/null
}
# start_checker <upstream id> <host of its route>: requests every 3 s until the checker exists.
start_checker() {
  for i in $(seq 1 20); do
    OUT_CHECK=$(curl -s -w '\n%{http_code}' -H "Host: $2" "$GW/upstream-check")
    BODY=${OUT_CHECK%$'\n'*}
    [ -n "$(checker_status "$1")" ] && return 0
    sleep 3
  done
  return 1
}
# Information only: the control API lists a checker, which does not prove probes (see above).
if start_checker service-gateway service-gateway-upstream-check.edge.svc.cluster.local \
   && [ "$(echo_name)" = gateway ] && [ "$(checker_status service-gateway)" = healthy ]; then
  echo "INFO  AC-15 after requests on the internal route, APISIX lists the checker of the upstream object"
else echo "INFO  AC-15 APISIX lists no checker after requests on the internal route (status '$(checker_status service-gateway)')"; fi
# A 503 on /health makes the node unhealthy (thresholds of the chart: 3 failures, 10 s).
DOWN=""
if start_checker service-gateway-down service-gateway-down-check.edge.svc.cluster.local; then
  for i in $(seq 1 30); do
    DOWN=$(checker_status service-gateway-down)
    [ "$DOWN" = unhealthy ] && break
    curl -s -o /dev/null -H "Host: service-gateway-down-check.edge.svc.cluster.local" "$GW/upstream-check"
    sleep 2
  done
fi
# Information only, not counted: in some runs APISIX 3.19 lists the checker with its node in the
# control API but sends no probe (root cause unknown). The transition itself is APISIX behaviour; the
# proof that probes run is the count at the real gateway above.
if [ "$DOWN" = unhealthy ]; then
  echo "INFO  AC-15 a 503 on /health made the node unhealthy"
else
  echo "INFO  AC-15 the node did not become unhealthy in this run (checker status '$DOWN'); see the comment above"
fi

# --- AC-19 ---
call /v1/edge/open/a -H "Authorization: Bearer $VALID"
USER=$(hdr x-userinfo | base64 -d 2>/dev/null | jq -r .preferred_username 2>/dev/null)
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ] && [ "$USER" = edge-user ]; then
  pass "AC-19 valid token: the gateway gets X-Userinfo of the caller"
else fail "AC-19 valid token" "status $STATUS, echo $(echo_name), user '$USER'"; fi
if [ "$(hdr x-allowed-scope-ids)" = 11111111-1111-1111-1111-111111111111 ] && [ "$(hdr x-allowed-pool-ids)" = 22222222-2222-2222-2222-222222222222 ]; then
  pass "AC-19 valid token: the gateway gets the scope headers of OPA"
else fail "AC-19 scope headers" "'$(hdr x-allowed-scope-ids)' '$(hdr x-allowed-pool-ids)'"; fi
if [ "$(echo_name)" = gateway ] && [ -z "$(hdr x-access-token)" ] && [ -z "$(hdr authorization)" ]; then
  pass "F-4 the gateway gets no token (no X-Access-Token, no Authorization)"
else fail "F-4 token forwarded" "x-access-token present: $([ -n "$(hdr x-access-token)" ] && echo yes || echo no), authorization present: $([ -n "$(hdr authorization)" ] && echo yes || echo no)"; fi

call /v1/edge/open/a
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ] && [ -z "$(hdr x-userinfo)" ] && [ -z "$(hdr x-allowed-scope-ids)" ]; then
  pass "AC-19 no token, OPA allows anonymous: the gateway gets no X-Userinfo and no scope header"
else fail "AC-19 anonymous allowed" "status $STATUS, echo $(echo_name), userinfo '$(hdr x-userinfo)'"; fi

call /v1/edge/closed/a
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "AC-19 no token, OPA denies anonymous: 401, the gateway gets no request"
else fail "AC-19 anonymous denied" "status $STATUS, echo $(echo_name)"; fi

call /v1/edge/open/a -H "Authorization: Bearer not-a-valid-token"
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "AC-19 invalid token: 401, the gateway gets no request (also on an open route)"
else fail "AC-19 invalid token" "status $STATUS, echo $(echo_name)"; fi

SHORT=$(token edge-short)
call /v1/edge/open/a -H "Authorization: Bearer $SHORT"
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ]; then
  pass "AC-19 short-lived token: valid before it expires"
else fail "AC-19 short-lived token before expiry" "status $STATUS, echo $(echo_name)"; fi
sleep 8
call /v1/edge/open/a -H "Authorization: Bearer $SHORT"
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "AC-19 expired token: 401, the gateway gets no request"
else fail "AC-19 expired token" "status $STATUS, echo $(echo_name)"; fi

# --- Edge case of section 5: OPA slow or down ---
call /v1/edge/opa-down/a -H "Authorization: Bearer $VALID"
if [ "$STATUS" = 403 ] && [ "$(echo_name)" = none ]; then
  pass "OPA down: APISIX denies the request (403), the gateway gets no request"
else fail "OPA down" "status $STATUS, echo $(echo_name)"; fi
call /v1/edge/opa-down/a
if [ "$STATUS" = 403 ] && [ "$(echo_name)" = none ]; then
  pass "OPA down, anonymous: APISIX denies the request (403), the gateway gets no request"
else fail "OPA down, anonymous" "status $STATUS, echo $(echo_name)"; fi

# --- AC-16 ---
call /v1/edge/open/a -H "X-Userinfo: $FORGED_USER" -H "X-Allowed-Scope-Ids: *" \
  -H "X-Allowed-Pool-Ids: 33333333-3333-3333-3333-333333333333" -H "X-Access-Token: forged"
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ] && [ -z "$(hdr x-userinfo)" ] && [ -z "$(hdr x-allowed-scope-ids)" ] \
   && [ -z "$(hdr x-allowed-pool-ids)" ] && [ -z "$(hdr x-access-token)" ]; then
  pass "AC-16 forged headers without a token: the gateway gets none of them"
else fail "AC-16 forged, anonymous" "status $STATUS, '$(hdr x-userinfo)' '$(hdr x-allowed-scope-ids)' '$(hdr x-allowed-pool-ids)'"; fi

call /v1/edge/open/a -H "Authorization: Bearer $VALID" -H "X-Userinfo: $FORGED_USER" -H "X-Allowed-Scope-Ids: *" \
  -H "X-Allowed-Pool-Ids: 33333333-3333-3333-3333-333333333333"
USER=$(hdr x-userinfo | base64 -d 2>/dev/null | jq -r .preferred_username 2>/dev/null)
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ] && [ "$USER" = edge-user ] \
   && [ "$(hdr x-allowed-scope-ids)" = 11111111-1111-1111-1111-111111111111 ] \
   && [ "$(hdr x-allowed-pool-ids)" = 22222222-2222-2222-2222-222222222222 ]; then
  pass "AC-16 forged headers with a token: the gateway gets only the values of APISIX and OPA"
else fail "AC-16 forged, with token" "status $STATUS, user '$USER', scopes '$(hdr x-allowed-scope-ids)', pools '$(hdr x-allowed-pool-ids)'"; fi

# --- F-4: no session path ---
call /v1/edge/closed/a -H "Cookie: session=forged; other=x"
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "F-4 a cookie does not authenticate a caller (the removal itself: next case)"
else fail "F-4 session cookie" "status $STATUS"; fi
call /v1/edge/open/a -H "Cookie: session=forged"
if [ "$STATUS" = 200 ] && [ -z "$(hdr cookie)" ]; then
  pass "F-4 the gateway gets no Cookie header"
else fail "F-4 cookie forwarded" "status $STATUS, cookie '$(hdr cookie)'"; fi

# --- AC-24 ---
call /v1/edge/open/a -H "Authorization: Bearer $VALID"
GW_NAME=$(echo_name)
call /v1/datasets/abc
if [ "$GW_NAME" = gateway ] && [ "$(echo_name)" = frost ]; then
  pass "AC-24 the module route reaches the gateway, another /v1/ path reaches FROST"
else fail "AC-24 priority" "module path -> $GW_NAME, other path -> $(echo_name)"; fi

# --- AC-3 ---
# APISIX itself must answer ("Route Not Found"): a 404 of an upstream (an echo, or the gateway with its
# RFC 9457 problem) would mean that the request reached it.
call /health
if [ "$STATUS" = 404 ] && [ "$(echo_name)" = none ] && echo "$BODY" | grep -q "Route Not Found" \
   && ! echo "$BODY" | grep -q "urn:civitas"; then
  pass "AC-3 /health is not reachable through APISIX"
else fail "AC-3 /health" "status $STATUS, echo $(echo_name)"; fi

# --- AC-14: the DELETE path of the APISIX configuration Job, against APISIX 3.19 ---
# With the gateway off, the Job deletes routes and services, then upstream objects, then plugin
# configurations, and accepts 200 and 404. First for ids that do not exist (every installation
# without the gateway), then for entries that exist, in the order of the Job.
ADMIN="http://apisix:9180/apisix/admin"
del() { curl -s -o /dev/null -w '%{http_code}' -X DELETE "$ADMIN/$1" -H "X-API-KEY: edge-test-admin-key"; }
CODES="$(del routes/sg-removed-none) $(del services/sg-removed-none) $(del upstreams/sg-removed-none) $(del plugin_configs/sg-removed-none)"
OK=true
for c in $CODES; do case "$c" in 200|404) ;; *) OK=false ;; esac; done
if [ "$OK" = true ] && [ "$(echo "$CODES" | wc -w)" = 4 ]; then
  pass "AC-14 DELETE of absent APISIX entries gives 200 or 404 ($CODES)"
else fail "AC-14 DELETE of absent entries" "$CODES"; fi
CODES=""
for id in service-gateway-upstream-check service-gateway-edge-open service-gateway-edge-closed \
          service-gateway-edge-opa-down service-gateway-real-check service-gateway-down-check; do
  CODES="$CODES $(del routes/$id) $(del services/$id)"
done
CODES="$CODES $(del upstreams/service-gateway) $(del plugin_configs/service-gateway-upstream-check) $(del plugin_configs/service-gateway-opa-down) $(del plugin_configs/service-gateway)"
CODES=${CODES# }
if [ "$CODES" = "200 200 200 200 200 200 200 200 200 200 200 200 200 200 200 200" ]; then
  pass "AC-14 DELETE in the order of the Job removes routes, services, the upstream object and a plugin configuration"
else fail "AC-14 DELETE in the order of the Job" "$CODES"; fi

echo "Passed: $PASSED, failed: $FAILED"
[ "$FAILED" = 0 ]
