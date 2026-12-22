#!/bin/bash
# Seeds APISIX for the edge test with the configuration of the deployment
# (civitas-core-deployment: components/apisix/charts/configuration/values.yaml for the global rule,
# components/service-gateway/apisix-plugins.yaml and apisix-routes.yaml). Keep the plugin sets in
# sync with those files; only the addresses differ (and ssl_verify, which has no effect on the
# http URLs of Keycloak). The health check values are the defaults of the configuration chart.
set -euo pipefail

ADMIN="http://apisix:9180/apisix/admin"
KEY="edge-test-admin-key"
SESSION_SECRET=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')
KEYCLOAK="http://keycloak:8080/realms/edge"

put() {
  curl -s --fail-with-body -o /dev/null -X PUT "$ADMIN/$1" -H "X-API-KEY: $KEY" -H "Content-Type: application/json" -d "$2" \
    || { echo "PUT $1 failed" >&2; exit 1; }
}

for i in $(seq 1 30); do
  curl -sf -o /dev/null "$ADMIN/routes" -H "X-API-KEY: $KEY" && break
  sleep 2
done

# Global rule of the deployment: removes identity and scope headers that a caller sends.
put global_rules/strip-forged-identity-headers '{
  "plugins": {
    "proxy-rewrite": {
      "_meta": {"priority": 10000},
      "headers": {"remove": ["X-Userinfo", "X-Access-Token", "X-Id-Token", "X-Allowed-Scope-Ids",
        "X-Allowed-Pool-Ids", "X-Refresh-Token", "X-Raw-ID-Token"]}
    }
  }
}'

# Plugin configuration "service-gateway" of the deployment.
put plugin_configs/service-gateway "$(jq -n --arg secret "$SESSION_SECRET" --arg kc "$KEYCLOAK" '{
  name: "service-gateway",
  desc: "Module routes of the service gateway",
  plugins: {
    "serverless-pre-function": {
      phase: "rewrite",
      functions: ["return function()\n  ngx.req.clear_header(\"Cookie\")\nend"]
    },
    "openid-connect": {
      client_id: "apisix-validator",
      client_secret: "edge-test-validator-secret",
      discovery: ($kc + "/.well-known/openid-configuration"),
      bearer_only: false,
      unauth_action: "pass",
      access_token_in_authorization_header: true,
      session: {secret: $secret},
      use_jwks: false,
      ssl_verify: false,
      set_userinfo_header: true,
      set_access_token_header: false,
      introspection_endpoint: ($kc + "/protocol/openid-connect/token/introspect"),
      introspection_endpoint_auth_method: "client_secret_post"
    },
    "proxy-rewrite": {headers: {remove: ["Authorization"]}},
    "limit-conn": {
      conn: 200, burst: 100, default_conn_delay: 0.1,
      key_type: "var", key: "server_addr", rejected_code: 503
    },
    opa: {
      host: "http://opa:8181",
      policy: "civitas/authz/decision",
      with_route: true, with_service: true, with_consumer: false,
      send_headers_upstream: ["X-Allowed-Scope-Ids", "X-Allowed-Pool-Ids"]
    },
    "request-id": {include_in_response: true}
  }
}')"

# The same plugin set with an OPA address that does not answer: an OPA outage on a module route.
put plugin_configs/service-gateway-opa-down "$(curl -s "$ADMIN/plugin_configs/service-gateway" -H "X-API-KEY: $KEY" \
  | jq '.value | del(.create_time, .update_time, .id) | .plugins.opa.host = "http://opa-down.invalid:8181" | .name = "service-gateway-opa-down"')"

put plugin_configs/service-gateway-upstream-check '{
  "name": "service-gateway-upstream-check",
  "plugins": {
    "limit-conn": {"conn": 200, "burst": 100, "default_conn_delay": 0.1,
      "key_type": "var", "key": "server_addr", "rejected_code": 503},
    "request-id": {"include_in_response": true}
  }
}'
put plugin_configs/frost-plain '{"name": "frost-plain", "plugins": {"request-id": {}}}'

# The upstream object of the gateway with the active health check, as the configuration chart
# creates it for an entry with upstreamId and healthCheck (APISIX runs an active check only on an
# upstream object).
put upstreams/service-gateway '{
  "type": "roundrobin", "nodes": {"gateway-echo:8080": 1},
  "timeout": {"connect": 6, "send": 6, "read": 6},
  "checks": {"active": {"type": "http", "http_path": "/health",
    "healthy": {"interval": 10, "successes": 2},
    "unhealthy": {"interval": 10, "http_failures": 3, "tcp_failures": 3, "timeouts": 3}}}
}'

# The real gateway behind APISIX, with the health check values of the chart: the path of the
# deployment (hook Job through APISIX and the internal route to the gateway) in run-tests.sh.
put upstreams/service-gateway-real '{
  "type": "roundrobin", "nodes": {"gateway-real:8080": 1},
  "timeout": {"connect": 6, "send": 6, "read": 6},
  "checks": {"active": {"type": "http", "http_path": "/health",
    "healthy": {"interval": 10, "successes": 2},
    "unhealthy": {"interval": 10, "http_failures": 3, "tcp_failures": 3, "timeouts": 3}}}
}'

# A second upstream object, on the other echo (its own target, so that its checker does not share a
# target with the one of service-gateway), whose probes ask the echo for a 503: shows that a 503 on
# /health makes the node unhealthy (the echo answers with the status of this request header).
put upstreams/service-gateway-down '{
  "type": "roundrobin", "nodes": {"frost-echo:8080": 1},
  "timeout": {"connect": 6, "send": 6, "read": 6},
  "checks": {"active": {"type": "http", "http_path": "/health",
    "req_headers": ["x-set-response-status-code: 503"],
    "healthy": {"interval": 10, "successes": 2},
    "unhealthy": {"interval": 10, "http_failures": 3, "tcp_failures": 3, "timeouts": 3}}}
}'

# Service and route with the same id, as the configuration chart of the deployment makes them.
# $1 id, $2 upstream node or "id:<upstream id>", $3 uri, $4 plugin config, $5 host, $6 priority (or empty)
route() {
  local up
  if [ "${2#id:}" != "$2" ]; then
    up=$(jq -n --arg id "${2#id:}" '{upstream_id: $id}')
  else
    up=$(jq -n --arg node "$2" '{upstream: {type: "roundrobin", nodes: {($node): 1}, timeout: {connect: 6, send: 6, read: 6}}}')
  fi
  put "services/$1" "$(jq -n --arg id "$1" --argjson up "$up" '{name: $id} + $up')"
  put "routes/$1" "$(jq -n --arg id "$1" --arg uri "$3" --arg pc "$4" --arg host "$5" \
    --arg prio "${6:-}" --argjson up "$up" '{
      name: $id, uri: $uri, service_id: $id, plugin_config_id: $pc, host: $host
    } + $up + (if $prio == "" then {} else {priority: ($prio | tonumber)} end)')"
}

API_HOST="api.edge.test"
# FROST: /v1/* without priority, as components/frost/apisix-routes.yaml.
route frost-server frost-echo:8080 "/v1/*" frost-plain "$API_HOST"
# Two module routes with the priority and the upstream object of components/service-gateway/apisix-routes.yaml.
route service-gateway-edge-open id:service-gateway "/v1/edge/open/*" service-gateway "$API_HOST" 20
route service-gateway-edge-closed id:service-gateway "/v1/edge/closed/*" service-gateway "$API_HOST" 20
route service-gateway-edge-opa-down id:service-gateway "/v1/edge/opa-down/*" service-gateway-opa-down "$API_HOST" 20
# The internal route of the deployment.
route service-gateway-upstream-check id:service-gateway "/upstream-check" service-gateway-upstream-check \
  "service-gateway-upstream-check.edge.svc.cluster.local"
route service-gateway-real-check id:service-gateway-real "/upstream-check" service-gateway-upstream-check \
  "service-gateway-real-check.edge.svc.cluster.local"
route service-gateway-down-check id:service-gateway-down "/upstream-check" service-gateway-upstream-check \
  "service-gateway-down-check.edge.svc.cluster.local"

echo "Seed done."
