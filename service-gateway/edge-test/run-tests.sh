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

# --- AC-19 ---
call /v1/edge/open/a -H "Authorization: Bearer $VALID"
USER=$(hdr x-userinfo | base64 -d 2>/dev/null | jq -r .preferred_username 2>/dev/null)
if [ "$STATUS" = 200 ] && [ "$(echo_name)" = gateway ] && [ "$USER" = edge-user ]; then
  pass "AC-19 valid token: the gateway gets X-Userinfo of the caller"
else fail "AC-19 valid token" "status $STATUS, echo $(echo_name), user '$USER'"; fi
if [ "$(hdr x-allowed-scope-ids)" = 11111111-1111-1111-1111-111111111111 ] && [ "$(hdr x-allowed-pool-ids)" = 22222222-2222-2222-2222-222222222222 ]; then
  pass "AC-19 valid token: the gateway gets the scope headers of OPA"
else fail "AC-19 scope headers" "'$(hdr x-allowed-scope-ids)' '$(hdr x-allowed-pool-ids)'"; fi
if [ -z "$(hdr x-access-token)" ]; then
  pass "F-4 the gateway gets no X-Access-Token"
else fail "F-4 X-Access-Token" "present"; fi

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
sleep 8
call /v1/edge/open/a -H "Authorization: Bearer $SHORT"
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "AC-19 expired token: 401, the gateway gets no request"
else fail "AC-19 expired token" "status $STATUS, echo $(echo_name)"; fi

# --- AC-16 ---
call /v1/edge/open/a -H "X-Userinfo: $FORGED_USER" -H "X-Allowed-Scope-Ids: *" \
  -H "X-Allowed-Pool-Ids: 33333333-3333-3333-3333-333333333333" -H "X-Access-Token: forged"
if [ "$STATUS" = 200 ] && [ -z "$(hdr x-userinfo)" ] && [ -z "$(hdr x-allowed-scope-ids)" ] \
   && [ -z "$(hdr x-allowed-pool-ids)" ] && [ -z "$(hdr x-access-token)" ]; then
  pass "AC-16 forged headers without a token: the gateway gets none of them"
else fail "AC-16 forged, anonymous" "status $STATUS, '$(hdr x-userinfo)' '$(hdr x-allowed-scope-ids)' '$(hdr x-allowed-pool-ids)'"; fi

call /v1/edge/open/a -H "Authorization: Bearer $VALID" -H "X-Userinfo: $FORGED_USER" -H "X-Allowed-Scope-Ids: *"
USER=$(hdr x-userinfo | base64 -d 2>/dev/null | jq -r .preferred_username 2>/dev/null)
if [ "$STATUS" = 200 ] && [ "$USER" = edge-user ] && [ "$(hdr x-allowed-scope-ids)" = 11111111-1111-1111-1111-111111111111 ]; then
  pass "AC-16 forged headers with a token: the gateway gets only the values of APISIX and OPA"
else fail "AC-16 forged, with token" "status $STATUS, user '$USER', scopes '$(hdr x-allowed-scope-ids)'"; fi

# --- F-4: no session path ---
call /v1/edge/closed/a -H "Cookie: session=forged; other=x"
if [ "$STATUS" = 401 ] && [ "$(echo_name)" = none ]; then
  pass "F-4 a session cookie does not authenticate a caller"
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
call /health
if [ "$STATUS" = 404 ] && [ "$(echo_name)" = none ]; then
  pass "AC-3 /health is not reachable through APISIX"
else fail "AC-3 /health" "status $STATUS, echo $(echo_name)"; fi

# --- AC-15: the first request starts the active health check on /health ---
# checker_status <route id>: the status of the nodes of its checker in the control API
checker_status() {
  curl -s http://apisix:9090/v1/healthcheck \
    | jq -r --arg id "$1" '[.[]? | select(.name == "/apisix/routes/" + $id) | .nodes[]?.status] | join(",")' 2>/dev/null
}
# wait_healthy <route id> <host header>
wait_healthy() {
  curl -s -o /dev/null -H "Host: $2" "$GW/upstream-check"
  STATUS_OF_CHECK=""
  for i in $(seq 1 15); do
    STATUS_OF_CHECK=$(checker_status "$1")
    [ "$STATUS_OF_CHECK" = healthy ] && return 0
    sleep 2
  done
  return 1
}
# The node of the deployment is the DNS name of the Service.
if wait_healthy service-gateway-upstream-check service-gateway-upstream-check.edge.svc.cluster.local; then
  pass "AC-15 DNS node: the active health check runs after the first request"
else fail "AC-15 DNS node" "checker status '$STATUS_OF_CHECK'; gateway requests on /health: see the log of gateway-echo"; fi
# The same with an IP node, to tell an APISIX limit from a fault of the configuration.
if wait_healthy service-gateway-upstream-check-ip service-gateway-upstream-check-ip.edge.svc.cluster.local; then
  pass "AC-15 IP node: the active health check runs after the first request (reference)"
else fail "AC-15 IP node (reference)" "checker status '$STATUS_OF_CHECK'"; fi
# Diagnosis only (not counted): the two variants of seed.sh.
for host in variant-route-only.edge.test variant-upstream-id.edge.test; do
  curl -s -o /dev/null -H "Host: $host" "$GW/upstream-check"
done
sleep 10
echo "Control API: $(curl -s http://apisix:9090/v1/healthcheck)"

echo "Passed: $PASSED, failed: $FAILED"
[ "$FAILED" = 0 ]
