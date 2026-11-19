#!/bin/bash
# Seeds APISIX for the edge test with the configuration of the deployment
# (civitas-core-deployment: components/apisix/charts/configuration/values.yaml for the global rule,
# components/service-gateway/apisix-plugins.yaml and apisix-routes.yaml). Keep the plugin sets in
# sync with those files; only the addresses differ.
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

put plugin_configs/service-gateway-upstream-check '{
  "name": "service-gateway-upstream-check",
  "plugins": {"request-id": {"include_in_response": true}}
}'
put plugin_configs/frost-plain '{"name": "frost-plain", "plugins": {"request-id": {}}}'

# Service and route with the same id, as the configuration chart of the deployment makes them.
# $1 id, $2 upstream node, $3 uri, $4 plugin config, $5 host, $6 priority (or empty), $7 checks (or empty)
route() {
  local upstream
  upstream=$(jq -n --arg node "$2" --argjson checks "${7:-null}" '{
    type: "roundrobin", nodes: {($node): 1}, timeout: {connect: 6, send: 6, read: 6}
  } + (if $checks then {checks: $checks} else {} end)')
  put "services/$1" "$(jq -n --arg id "$1" --argjson up "$upstream" '{name: $id, upstream: $up}')"
  put "routes/$1" "$(jq -n --arg id "$1" --arg uri "$3" --arg pc "$4" --arg host "$5" \
    --arg prio "${6:-}" --argjson up "$upstream" '{
      name: $id, uri: $uri, service_id: $id, plugin_config_id: $pc, upstream: $up, host: $host
    } + (if $prio == "" then {} else {priority: ($prio | tonumber)} end)')"
}

API_HOST="api.edge.test"
# FROST: /v1/* without priority, as components/frost/apisix-routes.yaml.
route frost-server frost-echo:8080 "/v1/*" frost-plain "$API_HOST"
# Two module routes with the priority of the rule in components/service-gateway/apisix-routes.yaml.
route service-gateway-edge-open gateway-echo:8080 "/v1/edge/open/*" service-gateway "$API_HOST" 20
route service-gateway-edge-closed gateway-echo:8080 "/v1/edge/closed/*" service-gateway "$API_HOST" 20
# The internal route with the active health check, as the configuration chart renders it.
route service-gateway-upstream-check gateway-echo:8080 "/upstream-check" service-gateway-upstream-check \
  "service-gateway-upstream-check.edge.svc.cluster.local" "" \
  '{"active":{"type":"http","http_path":"/health","healthy":{"interval":2,"successes":1},"unhealthy":{"interval":2,"http_failures":3,"tcp_failures":3,"timeouts":3}}}'

# Reference: the same check with the IP of the echo service as node.
ECHO_IP=$(getent hosts gateway-echo | awk '{print $1; exit}')
route service-gateway-upstream-check-ip "$ECHO_IP:8080" "/upstream-check" service-gateway-upstream-check \
  "service-gateway-upstream-check-ip.edge.svc.cluster.local" "" \
  '{"active":{"type":"http","http_path":"/health","healthy":{"interval":2,"successes":1},"unhealthy":{"interval":2,"http_failures":3,"tcp_failures":3,"timeouts":3}}}'

# Variants to find where APISIX 3.19 runs the active check (diagnosis of AC-15):
CHECKS='{"active":{"type":"http","http_path":"/health","healthy":{"interval":2,"successes":1},"unhealthy":{"interval":2,"http_failures":3,"tcp_failures":3,"timeouts":3}}}'
# a) a route with an inline upstream and no service
put routes/check-variant-route-only "$(jq -n --argjson checks "$CHECKS" '{
  name: "check-variant-route-only", uri: "/upstream-check", host: "variant-route-only.edge.test",
  plugin_config_id: "service-gateway-upstream-check",
  upstream: {type: "roundrobin", nodes: {"gateway-echo:8080": 1}, checks: $checks}}')"
# b) an upstream object, used by upstream_id
put upstreams/check-variant-upstream "$(jq -n --argjson checks "$CHECKS" '{
  type: "roundrobin", nodes: {"gateway-echo:8080": 1}, checks: $checks}')"
put routes/check-variant-upstream-id '{
  "name": "check-variant-upstream-id", "uri": "/upstream-check", "host": "variant-upstream-id.edge.test",
  "plugin_config_id": "service-gateway-upstream-check", "upstream_id": "check-variant-upstream"}'

echo "Seed done."
