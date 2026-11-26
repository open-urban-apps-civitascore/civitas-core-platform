#!/bin/bash
# =============================================================================
# Seed APISIX routes via Admin API
# =============================================================================
# Creates the static portal-backend route, service, and plugin config.
# Run after APISIX has started in traditional mode.
#
# Usage: ./seed-routes.sh [--allowall]
#   --allowall  Injects X-Allowed-Scope-Ids: * (dev shortcut, skips OPA scoping)
#
# Idempotent: uses PUT with fixed IDs, safe to re-run.

ADMIN_URL="${APISIX_ADMIN_URL:-http://localhost:9180}"
ADMIN_KEY="${APISIX_ADMIN_KEY:-edd1c9f034335f136f87ad84b625c8f1}"
# openid-connect session secret. With bearer_only=false, APISIX's openid-connect plugin DOES process
# session cookies, so this is a real authentication credential, NOT an inert schema value: anyone who
# knows it can mint session state that the gateway trusts. Therefore there is NO committed default —
# if not injected, a fresh RANDOM secret is generated per run (unguessable, never a known constant).
# PRODUCTION MUST inject a stable, strong OIDC_SESSION_SECRET (e.g. from a Kubernetes Secret).
OIDC_SESSION_SECRET="${OIDC_SESSION_SECRET:-$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')}"
if [ -z "$OIDC_SESSION_SECRET" ]; then
  echo "FATAL: could not derive an OIDC_SESSION_SECRET (inject one explicitly)" >&2
  exit 1
fi
MODE="authz"

if [ "$1" = "--allowall" ]; then
  MODE="allowall"
fi

echo "Seeding APISIX routes (mode: $MODE)..."

# Wait for Admin API to be ready
for i in $(seq 1 30); do
  if curl -sf -o /dev/null "$ADMIN_URL/apisix/admin/routes" -H "X-API-KEY: $ADMIN_KEY" 2>/dev/null; then
    echo "APISIX Admin API ready."
    break
  fi
  echo "Waiting for APISIX Admin API... ($i/30)"
  sleep 2
done

# 1. Create service: portal-backend
echo "Creating service: svc-portal-backend..."
curl -sf -X PUT "$ADMIN_URL/apisix/admin/services/svc-portal-backend" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "portal-backend",
    "desc": "Portal Backend API Service",
    "upstream": {
      "type": "roundrobin",
      "nodes": {
        "portal-backend:8089": 1
      },
      "timeout": {
        "connect": 6,
        "send": 6,
        "read": 6
      }
    }
  }' > /dev/null && echo " OK" || echo " FAILED"

# 2. Create service: frost-server
# Dummy upstream is required so APISIX resolves the service object and passes
# it to plugins (OPA uses input.service.name to identify the backend).
# Dynamic routes bring their own upstream_id; this upstream is never actually hit.
echo "Creating service: svc-frost-server..."
curl -sf -X PUT "$ADMIN_URL/apisix/admin/services/svc-frost-server" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "frost-server",
    "desc": "FROST Server (SensorThings API) - metadata for OPA backend identification",
    "upstream": {
      "type": "roundrobin",
      "nodes": { "127.0.0.1:1": 1 }
    }
  }' > /dev/null && echo " OK" || echo " FAILED"

# 3. Create plugin config
if [ "$MODE" = "allowall" ]; then
  echo "Creating plugin config: allow-all (wildcard scope)..."
  # Wildcard scope short-circuits pool filtering in the backend, but strip a
  # client-supplied X-Allowed-Pool-Ids anyway for parity/defense-in-depth.
  PROXY_REWRITE='{
    "headers": {
      "set": {
        "X-Allowed-Scope-Ids": "*"
      },
      "remove": ["X-Allowed-Pool-Ids"]
    }
  }'
  # In allow-all mode the rego policy's null-permission branch (main.rego, rule 1,
  # "authenticated_endpoint") returns {allow: true} with no "headers" field. The opa plugin
  # manages any header named in send_headers_upstream against its OWN decision response — with no
  # "headers" field there, it clears those header names from the upstream request, silently
  # undoing proxy-rewrite's wildcard "set" above (proxy-rewrite runs in an earlier phase, so its
  # header IS present when opa's plugin runs, but opa scrubs it before proxying upstream). Omit
  # send_headers_upstream here (it requires >=1 items, so it can't just be emptied) so
  # proxy-rewrite's wildcard is the only thing touching these headers.
  OPA_SEND_HEADERS_UPSTREAM_JSON=""
else
  echo "Creating plugin config: full authz (OPA scope filtering)..."
  PROXY_REWRITE='{
    "headers": {
      "remove": ["X-Allowed-Scope-Ids", "X-Allowed-Pool-Ids"]
    }
  }'
  OPA_SEND_HEADERS_UPSTREAM_JSON='"send_headers_upstream": ["X-Allowed-Scope-Ids", "X-Allowed-Pool-Ids"],'
fi

curl -sf -X PUT "$ADMIN_URL/apisix/admin/plugin_configs/1" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d "{
    \"desc\": \"Standard auth + authz (openid-connect + OPA)\",
    \"plugins\": {
      \"serverless-pre-function\": {
        \"phase\": \"rewrite\",
        \"functions\": [
          \"return function(conf, ctx) ngx.req.clear_header('X-Userinfo'); ngx.req.clear_header('X-Access-Token'); ngx.req.clear_header('X-Id-Token') end\",
          \"return function() local uri = ngx.var.uri; if uri and ngx.re.find(uri, '^/v1/datasets/[^/]+/[^/]+/\$', 'jo') then ngx.req.set_uri(string.sub(uri, 1, -2), false) end end\"
        ]
      },
      \"openid-connect\": {
        \"client_id\": \"apisix-validator\",
        \"client_secret\": \"unused-for-jwks-validation\",
        \"discovery\": \"http://civitas-keycloak:8080/realms/civitas-core/.well-known/openid-configuration\",
        \"bearer_only\": false,
        \"unauth_action\": \"pass\",
        \"access_token_in_authorization_header\": true,
        \"session\": { \"secret\": \"$OIDC_SESSION_SECRET\" },
        \"use_jwks\": true,
        \"ssl_verify\": false,
        \"set_userinfo_header\": true
      },
      \"opa\": {
        \"host\": \"http://civitas-opa:8181\",
        \"policy\": \"civitas/authz/decision\",
        $OPA_SEND_HEADERS_UPSTREAM_JSON
        \"with_route\": true,
        \"with_service\": true,
        \"with_consumer\": false
      },
      \"civitas-request-facts\": {},
      \"proxy-rewrite\": $PROXY_REWRITE,
      \"request-id\": {
        \"include_in_response\": true
      }
    }
  }" > /dev/null && echo " OK" || echo " FAILED"

# 4. Create route: portal-backend API
# Host-agnostic management API catch-all (issue #1368): the frontend reaches it on
# localhost:9080. The per-named-API FROST proxies live under api.localhost/v1/datasets/{id}/{slug}
# (one route per slug) and are created dynamically by the APISIX saga handler — they match a more specific URI and
# therefore wins over this /v1/* catch-all on the API vhost.
echo "Creating route: portal-backend-api (/v1/*)..."
curl -sf -X PUT "$ADMIN_URL/apisix/admin/routes/portal-backend-api" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "Portal Backend API",
    "uri": "/v1/*",
    "service_id": "svc-portal-backend",
    "plugin_config_id": "1",
    "status": 1
  }' > /dev/null && echo " OK" || echo " FAILED"

# 5. Create route: deny the old internal NGSI-LD @context path
# The @context documents come from the context backend (civitas-ngsild-contexts, design 11.11), which
# APISIX does not route to; portal-backend no longer serves /v1/contexts/{urn}. The route stays as
# defence in depth (D11). Clients load a @context through a named NGSI-LD API:
# /v1/datasets/{id}/{slug}/ngsi-ld/v1/jsonldContexts/{urn}, with the access rules of the Dataset.
# This route matches /v1/contexts/* for all methods, with a priority above the /v1/* route of
# step 4, and answers 404 itself, so the request never reaches portal-backend. APISIX 3.17 fails
# (500) on a route that has a service but no plugins, so the route has a plugin and no upstream.
# fault-injection is not enabled in apisix_conf/config.yaml; serverless-pre-function is, so it ends
# the request in the rewrite phase.
echo "Creating route: ngsi-ld-contexts-deny (/v1/contexts/*)..."
curl -sf -X DELETE "$ADMIN_URL/apisix/admin/routes/ngsi-ld-contexts" \
  -H "X-API-KEY: $ADMIN_KEY" > /dev/null 2>&1 || true
curl -sf -X PUT "$ADMIN_URL/apisix/admin/routes/ngsi-ld-contexts-deny" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "Old NGSI-LD @context path of portal-backend (denied, defence in depth)",
    "uri": "/v1/contexts/*",
    "priority": 10,
    "plugins": {
      "serverless-pre-function": {
        "phase": "rewrite",
        "functions": [
          "return function() local core = require(\"apisix.core\"); core.response.set_header(\"Content-Type\", \"application/json\"); return core.response.exit(404, {error_msg = \"Not Found\"}) end"
        ]
      }
    },
    "status": 1
  }' > /dev/null && echo " OK" || echo " FAILED"

# 6. Settings of the gateway for the ngsi-ld-guard plugin (plugin metadata, the same for every
# NGSI-LD route; the routes carry only the facts of their Dataset). history_enabled must match
# SCORPIO_HISTORY_AUTORECORDING in ngsi-ld/docker-compose.yml. Without the metadata every NGSI-LD
# route answers 503. Schema: apisix-plugins/ngsi-ld-guard (metadata_schema).
echo "Setting plugin metadata: ngsi-ld-guard..."
curl -sf -X PUT "$ADMIN_URL/apisix/admin/plugin_metadata/ngsi-ld-guard" \
  -H "X-API-KEY: $ADMIN_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "broker_url": "http://civitas-scorpio:9090",
    "opa_url": "http://civitas-opa:8181",
    "history_enabled": '"${NGSILD_HISTORY_ENABLED:-true}"',
    "anonymous_max_lifetime_seconds": 3600
  }' > /dev/null && echo " OK" || echo " FAILED"

echo "APISIX route seeding complete."
