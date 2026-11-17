#!/usr/bin/env bash
# ----------------------------------------------------------------------------
# NGSI-LD end-to-end smoke test for the dev environment (lean variant).
#
# Builds two Datasets with an NGSI-LD storage through the portal API:
#   P  open data, filled by a SQL pipeline and through the API
#   W  private, filled only through the API
# Each Dataset is one Scorpio tenant (one schema). The test checks the release saga, the pipeline
# write, API reads and writes with validation, the Dataset boundary (the gateway sets the tenant from
# the route, also over a tenant header of the client), subscriptions, the Temporal API, the public
# @context and the context backend (folder of a Dataset after release, gone after unrelease and
# delete), unrelease (subscriptions kept, no notification), the deletion of subscriptions that the
# settings of the named API no longer allow, and delete. Each release and unrelease waits for the end
# of its saga.
#
# Prerequisites: ./start-portal-dev.sh with --authz=full, NiFi and the NGSI-LD stack running, with
# the patched Scorpio image of the platform (civitas/scorpio:6.0.1-patch10, scorpio/patches) in schema
# mode. The unpatched image has no tenant schemas and loads the public jsonldContext of a
# subscription itself: sections 7 and 8 then fail.
# Usage:  ./smoke-test.sh            # runs everything and deletes the Datasets at the end
#         KEEP=true ./smoke-test.sh  # keeps the Datasets for manual checks
# ----------------------------------------------------------------------------
set -euo pipefail

API=${API:-http://localhost:9080}        # APISIX
API_HOST=${API_HOST_HEADER:-api.localhost}
KEYCLOAK=${KEYCLOAK:-http://localhost:8080}
SCORPIO=${SCORPIO:-http://localhost:9090}
# Context backend (civitas-ngsild-contexts, C12): loopback ports of ngsi-ld/docker-compose.yml.
CONTEXTS_READ=${CONTEXTS_READ:-http://localhost:9095}
CONTEXTS_WRITE=${CONTEXTS_WRITE:-http://localhost:9096}
# DEV ONLY credentials of the write listener (ngsi-ld/context-backend/htpasswd).
CONTEXTS_AUTH=${CONTEXTS_AUTH:-config-adapter-ngsild:dev-only-context-store-password}
RUN_ID=$(date +%s)
TYPE=WeatherObserved
FAILURES=0

pass() { echo "  PASS  $*"; }
fail() { echo "  FAIL  $*"; FAILURES=$((FAILURES + 1)); }
check() { # check <description> <expected> <actual>
    if [ "$2" = "$3" ]; then pass "$1"; else fail "$1 (expected '$2', got '$3')"; fi
}
psql_ngsild() { docker exec -i civitas-ngsild-db psql -U ngb -tA "$@"; }

token() {
    curl -sf -X POST "$KEYCLOAK/realms/civitas-core/protocol/openid-connect/token" \
        -u portal-frontend:dev-only-portal-frontend-secret \
        -d grant_type=password -d username=dev@civitas.local -d password=dev123 |
        python3 -c 'import json,sys; print(json.load(sys.stdin)["access_token"])'
}
TOKEN=$(token)
AUTH="Authorization: Bearer $TOKEN"

# Second and third client (F-13): a portal user is created through the API, the config adapter
# creates it in Keycloak, and the test sets a password through the Keycloak admin API.
kc_admin() {
    curl -sf -X POST "$KEYCLOAK/realms/master/protocol/openid-connect/token" \
        -d grant_type=password -d client_id=admin-cli -d username=admin -d password=admin |
        python3 -c 'import json,sys; print(json.load(sys.stdin)["access_token"])'
}
user_token() { # user_token <email> [group name]
    local email=$1 group=${2:-} uid gid kcid admin
    uid=$(mgmt POST /users "{\"firstName\":\"Smoke\",\"lastName\":\"User\",\"email\":\"$email\"}" | jget 'd["id"]')
    if [ -n "$group" ]; then
        gid=$(mgmt GET "/groups?size=200" | jget "[g['id'] for g in (d.get('content', d) if isinstance(d, dict) else d) if g['name'] == '$group'][0]")
        mgmt PUT "/users/$uid/groups" "[\"$gid\"]" >/dev/null
    fi
    for _ in $(seq 1 30); do
        [ -n "$(docker exec postgis-dev-env psql -U admin -d portal_backend -tAc "SELECT external_id FROM users WHERE email='$email'" 2>/dev/null)" ] && break
        sleep 2
    done
    admin=$(kc_admin)
    kcid=$(curl -s -H "Authorization: Bearer $admin" "$KEYCLOAK/admin/realms/civitas-core/users?email=$email&exact=true" | jget 'd[0]["id"]')
    curl -s -X PUT -H "Authorization: Bearer $admin" -H "Content-Type: application/json" \
        "$KEYCLOAK/admin/realms/civitas-core/users/$kcid" -d '{"emailVerified":true,"requiredActions":[],"enabled":true}' >/dev/null
    curl -s -X PUT -H "Authorization: Bearer $admin" -H "Content-Type: application/json" \
        "$KEYCLOAK/admin/realms/civitas-core/users/$kcid/reset-password" -d '{"type":"password","value":"smoke123","temporary":false}' >/dev/null
    curl -sf -X POST "$KEYCLOAK/realms/civitas-core/protocol/openid-connect/token" \
        -u portal-frontend:dev-only-portal-frontend-secret \
        -d grant_type=password -d username="$email" -d password=smoke123 |
        python3 -c 'import json,sys; print(json.load(sys.stdin)["access_token"])'
}

# Management API (portal-backend through APISIX).
mgmt() { # mgmt <method> <path> [json]
    curl -s -X "$1" "$API/v1$2" -H "$AUTH" -H "Content-Type: application/json" ${3:+-d "$3"}
}
jget() { python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }
mgmt_code() { # mgmt_code <method> <path> [json]: HTTP status, body in /tmp/mgmt-body
    curl -s -o /tmp/mgmt-body -w '%{http_code}' -X "$1" "$API/v1$2" -H "$AUTH" \
        -H "Content-Type: application/json" ${3:+-d "$3"}
}

# NGSI-LD API of a Dataset (api.localhost virtual host). ngsi <dataset> <method> <path> [json] [curl args...]
ngsi() {
    local ds=$1 method=$2 path=$3 body=${4:-}
    shift 4 2>/dev/null || shift $#
    curl -s -o /tmp/ngsi-body -D /tmp/ngsi-headers -w '%{http_code}' -X "$method" \
        -H "Host: $API_HOST" "$API/v1/datasets/$ds/ngsi-ld/ngsi-ld/v1$path" \
        ${body:+-H "Content-Type: application/ld+json" -d "$body"} "$@"
}
# Scorpio directly (debug port): the ground truth, without the plugin.
scorpio() { # scorpio <dataset> <path>: direct read in the tenant of the Dataset
    curl -s -o /tmp/scorpio-body -w '%{http_code}' -H "NGSILD-Tenant: $1" "$SCORPIO/ngsi-ld/v1$2"; }
# Context backend directly (debug ports). ctx_read <path> [curl args...]; ctx_write <path> [curl args...]
ctx_read() { local p=$1; shift; curl -s -o /tmp/ctx-body -D /tmp/ctx-headers -w '%{http_code}' "$@" "$CONTEXTS_READ$p"; }
ctx_write() { local p=$1; shift; curl -s -o /tmp/ctx-body -w '%{http_code}' "$@" "$CONTEXTS_WRITE$p"; }

SCORPIO_IMAGE=$(docker inspect civitas-scorpio --format '{{.Config.Image}}' 2>/dev/null || true)
case "$SCORPIO_IMAGE" in
    *patch*) pass "patched Scorpio image ($SCORPIO_IMAGE)" ;;
    *) fail "Scorpio image '$SCORPIO_IMAGE' is not the patched image of the platform (Q23); the subscription checks will fail" ;;
esac

echo "== 1. Source data (SQL table in civitas-ngsild-db)"
psql_ngsild -d ngb -c "SELECT 1 FROM pg_database WHERE datname='ngsild_demo'" | grep -q 1 ||
    psql_ngsild -d ngb -c "CREATE DATABASE ngsild_demo" >/dev/null
psql_ngsild -d ngsild_demo >/dev/null <<'SQL'
DROP TABLE IF EXISTS weather_src;
CREATE TABLE weather_src (id text PRIMARY KEY, temperature double precision, status text,
                          "dateObserved" text);
INSERT INTO weather_src VALUES
  ('station-1', 21.5, 'ok', '2026-10-13T10:00:00Z'),
  ('station-2', 18.0, 'ok', '2026-10-13T10:00:00Z');
-- Master data of the same stations from a second source (AC-46: two Pipelines, one Data storage).
DROP TABLE IF EXISTS weather_loc;
CREATE TABLE weather_loc (id text PRIMARY KEY, location text);
INSERT INTO weather_loc VALUES
  ('station-1', '{"type":"Point","coordinates":[7.62,51.96]}');
SQL
pass "source tables weather_src (2 rows) and weather_loc (1 row)"

echo "== 2. Data structure"
DS_ID=$(mgmt POST /datastructures "{\"name\":\"NGSI-LD lean $RUN_ID\",\"description\":\"smoke\",\"assignments\":[]}" | jget 'd["id"]')
VERSION=$(mgmt POST "/datastructures/$DS_ID/versions" '{
  "description": "smoke", "modelName": "WeatherObserved", "styles": {},
  "model": { "$schema": "https://json-schema.org/draft/2020-12/schema", "title": "WeatherObserved", "type": "object",
    "properties": {
      "id": { "type": "string", "x-core-primaryKey": true },
      "temperature": { "type": "number" },
      "status": { "type": "string" },
      "refDevice": { "type": "string", "format": "uri" },
      "location": { "$ref": "https://geojson.org/schema/Point.json" },
      "dateObserved": { "type": "string", "format": "date-time" } } } }')
VERSION_ID=$(echo "$VERSION" | jget 'd["id"]')
mgmt POST "/datastructures/$DS_ID/versions/$VERSION_ID/release" >/dev/null
mgmt POST "/datastructures/$DS_ID/release" >/dev/null
ELEMENT=$(mgmt GET "/datastructures/$DS_ID/versions/$VERSION_ID" | jget 'd["modelUrn"]')
[ -n "$ELEMENT" ] && pass "data structure released ($ELEMENT)" || fail "data structure"

echo "== 3. Data source"
SQL_SRC=$(mgmt POST /datasources "{\"name\":\"NGSI-LD lean SQL $RUN_ID\",\"description\":\"smoke\",
  \"connector\":{\"connectorType\":\"SQL\",\"driver\":\"postgres\",\"dsn\":\"postgres://civitas-ngsild-db:5432/ngsild_demo\",
  \"user\":\"ngb\",\"password\":\"ngb\",\"table\":\"weather_src\",\"columns\":[\"*\"]},
  \"dataStructureVersionId\":\"$VERSION_ID\",\"assignments\":[]}")
SQL_SRC_ID=$(echo "$SQL_SRC" | jget 'd["id"]')
mgmt POST "/datasources/$SQL_SRC_ID/release" >/dev/null
SQL_SRC_URN=$(mgmt GET "/datasources/$SQL_SRC_ID" | jget 'd["configurationUrn"]')
LOC_SRC_ID=$(mgmt POST /datasources "{\"name\":\"NGSI-LD lean SQL locations $RUN_ID\",\"description\":\"smoke\",
  \"connector\":{\"connectorType\":\"SQL\",\"driver\":\"postgres\",\"dsn\":\"postgres://civitas-ngsild-db:5432/ngsild_demo\",
  \"user\":\"ngb\",\"password\":\"ngb\",\"table\":\"weather_loc\",\"columns\":[\"*\"]},
  \"dataStructureVersionId\":\"$VERSION_ID\",\"assignments\":[]}" | jget 'd["id"]')
mgmt POST "/datasources/$LOC_SRC_ID/release" >/dev/null
LOC_SRC_URN=$(mgmt GET "/datasources/$LOC_SRC_ID" | jget 'd["configurationUrn"]')
[ -n "$SQL_SRC_URN" ] && [ -n "$LOC_SRC_URN" ] && pass "data sources SQL (measurements, locations)" || fail "data sources ($SQL_SRC)"

echo "== 4. Datasets P (open data, pipeline) and W (private, API only)"
# Without <writesEnabled> the request does not send the field: "Enable data writes" keeps its default (off).
# The allowlist of notification targets is on the named API (R-49). Every PATCH of the named APIs
# must send it again: a named API without the field gets an empty allowlist.
ALLOWLIST='["http://hook.example.test/"]'
dataset() { # dataset <name> <openData>
    mgmt POST /datasets "{\"name\":\"$1\",\"description\":\"smoke\",\"openDataAccess\":$2}" | jget 'd["id"]'
}
# An NGSI-LD named API needs an NGSI-LD Data storage of its Dataset, so it is added after the sink.
api() { # api <dataset> <subscriptionsEnabled> [writesEnabled]
    mgmt PATCH "/datasets/$1" "{\"namedApis\":[{\"name\":\"NGSI-LD\",\"slug\":\"ngsi-ld\",\"standard\":\"NGSI_LD\",\"version\":\"1.9\",\"subscriptionsEnabled\":$2${3:+,\"writesEnabled\":$3},
      \"notificationAllowlist\":$ALLOWLIST}]}" >/dev/null
}
# P: "Enable subscriptions" on; W: off (default, AC-55). Both: "Enable data writes" on, because
# the API checks below write into P and W (AC-51). 11c checks the switch off (AC-50).
P=$(dataset "NGSI-LD lean P $RUN_ID" true)
W=$(dataset "NGSI-LD lean W $RUN_ID" false)
sink() { # sink <dataset>
    mgmt POST "/datasets/$1/datasinks" "{\"dataSinkType\":\"NGSI_LD\",\"configuration\":{\"element\":\"$ELEMENT\",
      \"entityType\":\"$TYPE\"}}"
}
SINK=$(sink "$P"); SINK_ID=$(echo "$SINK" | jget 'd["id"]'); SINK_URN=$(echo "$SINK" | jget 'd["configurationUrn"]')
sink "$W" >/dev/null
api "$P" true true
api "$W" false true
check "named API of P has the allowlist of notification targets (R-49)" "True" \
    "$(mgmt GET "/datasets/$P" | jget "d['namedApis'][0]['notificationAllowlist'] == $ALLOWLIST")"
check "allowlist in the configuration of a Data storage rejected (R-49)" "400 True" \
    "$(mgmt_code POST "/datasets/$W/datasinks" "{\"dataSinkType\":\"NGSI_LD\",\"configuration\":{\"element\":\"$ELEMENT\",
      \"entityType\":\"$TYPE\",\"notificationAllowlist\":$ALLOWLIST}}") $(grep -q 'accept only the keys' /tmp/mgmt-body && echo True || echo False)"
check "internal host in the allowlist of a named API rejected (E5, R-49)" "400 True" \
    "$(mgmt_code POST /datasets "{\"name\":\"NGSI-LD lean bad allowlist $RUN_ID\",\"description\":\"smoke\",\"openDataAccess\":false,
      \"namedApis\":[{\"name\":\"NGSI-LD\",\"slug\":\"ngsi-ld\",\"standard\":\"NGSI_LD\",\"notificationAllowlist\":[\"http://localhost/\"]}]}") $(grep -q 'notificationAllowlist\[0\]' /tmp/mgmt-body && echo True || echo False)"
check "entity type that is a core term (Feature) rejected at the portal (D9)" "400 True" \
    "$(mgmt_code POST "/datasets/$W/datasinks" "{\"dataSinkType\":\"NGSI_LD\",\"configuration\":{\"element\":\"$ELEMENT\",
      \"entityType\":\"Feature\"}}") $(grep -q 'NGSI-LD core context' /tmp/mgmt-body && echo True || echo False)"
pipeline() { # pipeline <name> <sourceId> <sourceUrn>
    mgmt POST "/datasets/$P/pipelines" "{\"name\":\"$1\",\"description\":\"smoke\",
  \"dataSourceIds\":[\"$2\"],\"dataSinkIds\":[\"$SINK_ID\"],
  \"model\":{\"nodes\":[
    {\"id\":\"00000000-0000-4000-8000-000000000001\",\"kind\":\"start\",\"label\":\"Start\"},
    {\"id\":\"00000000-0000-4000-8000-000000000002\",\"kind\":\"source\",\"label\":\"Source\",\"sourceRef\":\"$3\"},
    {\"id\":\"00000000-0000-4000-8000-000000000003\",\"kind\":\"sink\",\"label\":\"Sink\",\"sinkRef\":\"$SINK_URN\"},
    {\"id\":\"00000000-0000-4000-8000-000000000004\",\"kind\":\"end\",\"label\":\"End\"}],
  \"edges\":[
    {\"id\":\"00000000-0000-4000-8000-0000000000e1\",\"source\":\"00000000-0000-4000-8000-000000000001\",\"target\":\"00000000-0000-4000-8000-000000000002\"},
    {\"id\":\"00000000-0000-4000-8000-0000000000e2\",\"source\":\"00000000-0000-4000-8000-000000000002\",\"target\":\"00000000-0000-4000-8000-000000000003\"},
    {\"id\":\"00000000-0000-4000-8000-0000000000e3\",\"source\":\"00000000-0000-4000-8000-000000000003\",\"target\":\"00000000-0000-4000-8000-000000000004\"}]}}" |
    jget 'd["id"]'
}
P1=$(pipeline "SQL to NGSI-LD" "$SQL_SRC_ID" "$SQL_SRC_URN")
# AC-46: a second Pipeline writes into the same NGSI-LD Data storage.
P2=$(pipeline "Locations to NGSI-LD" "$LOC_SRC_ID" "$LOC_SRC_URN")
[ -n "$P" ] && [ -n "$W" ] && [ -n "$P1" ] && pass "datasets P=$P W=$W, pipeline in P" || fail "dataset setup"
check "second Pipeline on the same NGSI-LD Data storage accepted (AC-46)" "True" "$([ -n "$P2" ] && echo True || echo False)"

echo "== 5. Stage and release (saga)"
# Waits until no saga of the Dataset runs, at most 5 minutes. The portal sets the status when it
# accepts a release or an unrelease; only the end of the saga shows its result.
wait_saga() { # wait_saga <dataset>
    for _ in $(seq 1 100); do
        [ "$(mgmt GET "/datasets/$1" | jget 'd.get("pendingSagaType") or ""')" = "" ] && return 0
        sleep 3
    done
    fail "saga of $1 still running after 5 min"
}
# Release and wait for the end of the saga; prints the status.
release() {
    wait_saga "$1"
    mgmt POST "/datasets/$1/stage" >/dev/null
    mgmt POST "/datasets/$1/release" >/dev/null
    wait_saga "$1"
    mgmt GET "/datasets/$1" | jget 'd["dataSetStatus"]'
}
# Unrelease and wait for the end of the saga, which first waits for running NGSI-LD writes (the
# request timeout of the route, AC-57); prints the status.
unrelease() {
    wait_saga "$1"
    mgmt POST "/datasets/$1/unrelease" >/dev/null
    wait_saga "$1"
    mgmt GET "/datasets/$1" | jget 'd["dataSetStatus"]'
}
check "P AVAILABLE after release saga" "AVAILABLE" "$(release "$P")"
check "W AVAILABLE after release saga" "AVAILABLE" "$(release "$W")"
printf 'P=%s\nW=%s\n' "$P" "$W" > /tmp/ngsild-lean-smoke.env

CTX=$(mgmt GET "/datasets/$P" | jget '[l["href"] for a in d["namedApis"] for l in a.get("links", [])][0]')
[ -n "$CTX" ] && pass "API discovery lists the @context link" || fail "no @context link in the named API"
LINK="Link: <$CTX>; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\""
CTX_ID=${CTX##*/jsonldContexts/}
# Each Dataset has its own @context URL below its named API (D1); the plugin rejects the URL of P in W.
CTX_W=$(mgmt GET "/datasets/$W" | jget '[l["href"] for a in d["namedApis"] for l in a.get("links", [])][0]')
LINK_W="Link: <$CTX_W>; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\""
CTX_TYPE=${CTX_ID##*:}
check "@context link points to the named API of P (D1)" "True" \
    "$(case "$CTX" in */v1/datasets/$P/*/ngsi-ld/v1/jsonldContexts/*) echo True ;; *) echo False ;; esac)"
check "@context through the named API, anonymous on open data (AC-3)" "200" "$(ngsi "$P" GET "/jsonldContexts/$CTX_ID" "")"
check "@context is JSON-LD and private" "True" \
    "$(grep -qi '^content-type: application/ld+json' /tmp/ngsi-headers && grep -qi '^cache-control: private' /tmp/ngsi-headers && echo True || echo False)"
check "@context IRIs have no version and no API base (D2)" "True" \
    "$(jget 'str(not any(isinstance(v, str) and (":1.0.0#" in v or "/v1/contexts/" in v) for c in d["@context"] if isinstance(c, dict) for v in c.values()))' < /tmp/ngsi-body)"
check "@context has a term for the entity type $CTX_TYPE and no own @vocab (V-2)" "True" \
    "$(jget "str(d['@context'][0].get('$CTX_TYPE', '').endswith('#$CTX_TYPE') and '@vocab' not in d['@context'][0])" < /tmp/ngsi-body)"
check "@context has no own term for the core terms status and location (D9)" "True" \
    "$(jget "str('status' not in d['@context'][0] and 'location' not in d['@context'][0])" < /tmp/ngsi-body)"
echo "== 5a. Context backend (C12, design 11.11)"
check "folder of P on the read listener after release (D11)" "200" "$(ctx_read "/$P/$CTX_ID")"
check "read listener answers application/ld+json" "True" \
    "$(grep -qi '^content-type: application/ld+json' /tmp/ctx-headers && echo True || echo False)"
check "folder of W on the read listener after release (D11)" "200" "$(ctx_read "/$W/$CTX_ID")"
check "read listener rejects PUT (C12)" "405" "$(ctx_read "/$P/$CTX_ID" -X PUT --data-binary '{}')"
check "read listener rejects DELETE (C12)" "405" "$(ctx_read "/$P/" -X DELETE)"
check "read listener has no listing (C12)" "404" "$(ctx_read "/")"
check "read listener: a folder is 404 (C12)" "404" "$(ctx_read "/$P/")"
check "write listener rejects a listing without credentials (C12)" "401" "$(ctx_write "/")"
check "write listener rejects PUT without credentials (C12)" "401" \
    "$(ctx_write "/$P/$CTX_ID" -X PUT --data-binary '{}')"
check "write listener rejects wrong credentials (C12)" "401" "$(ctx_write "/" -u config-adapter-ngsild:wrong)"
check "write listener lists the folder of P (RECONCILE)" "True" \
    "$(ctx_write "/" -u "$CONTEXTS_AUTH" >/dev/null; jget "str(any(e.get('name') == '$P' and e.get('type') == 'directory' for e in d))" < /tmp/ctx-body)"
# D14: a document that the plugin configuration names but the backend lacks is a backend fault: 502.
ctx_read "/$P/$CTX_ID" >/dev/null; cp /tmp/ctx-body /tmp/ctx-saved
check "remove the document of P on the write listener (test setup)" "204" \
    "$(ctx_write "/$P/$CTX_ID" -u "$CONTEXTS_AUTH" -X DELETE)"
check "@context missing on the backend: 502 through the named API (D14)" "502" \
    "$(ngsi "$P" GET "/jsonldContexts/$CTX_ID" "")"
check "restore the document of P on the write listener (test setup)" "201" \
    "$(ctx_write "/$P/$CTX_ID" -u "$CONTEXTS_AUTH" -X PUT -H "Content-Type: application/ld+json" --data-binary @/tmp/ctx-saved)"
check "@context through the named API again after the restore" "200" "$(ngsi "$P" GET "/jsonldContexts/$CTX_ID" "")"
check "@context of the URN without the entity type: 404 (V-2)" "404" "$(ngsi "$P" GET "/jsonldContexts/${CTX_ID%:*}" "")"
DRAFT_ID=$(mgmt POST "/datastructures/$DS_ID/versions" '{"description": "smoke draft", "modelName": "WeatherObserved",
  "styles": {}, "model": { "title": "WeatherObserved", "type": "object",
    "properties": { "id": { "type": "string", "x-core-primaryKey": true }, "temperature": { "type": "number" } } } }' | jget 'd["id"]')
DRAFT_URN=$(mgmt GET "/datastructures/$DS_ID/versions/$DRAFT_ID" | jget 'd["modelUrn"]')
check "@context of a Draft version through the named API: 404 (AC-4)" "404" \
    "$(ngsi "$P" GET "/jsonldContexts/$DRAFT_URN:$TYPE" "")"
check "@context of an unknown ID: 404 (AC-12)" "404" "$(ngsi "$P" GET "/jsonldContexts/urn:unknown:1.0.0:Unknown" "")"
check "@context of private W: anonymous 401 (AC-3)" "401" "$(ngsi "$W" GET "/jsonldContexts/$CTX_ID" "")"
check "jsonldContexts list stays blocked (AC-12)" "401" "$(ngsi "$P" GET "/jsonldContexts" "")"
check "jsonldContexts list stays blocked with a login (AC-12)" "403" "$(ngsi "$P" GET "/jsonldContexts" "" -H "$AUTH")"
check "old public @context path blocked at the gateway (D7)" "404" \
    "$(curl -s -o /dev/null -w '%{http_code}' -H "Host: $API_HOST" "$API/v1/contexts/$CTX_ID")"
check "old public @context path blocked also with a login (D7)" "404" \
    "$(curl -s -o /dev/null -w '%{http_code}' -H "Host: $API_HOST" -H "$AUTH" "$API/v1/contexts/$CTX_ID")"
routes_of() { # routes_of <dataset>: the number of APISIX routes of the Dataset; an error without a list
    curl -s -H "X-API-KEY: ${APISIX_ADMIN_KEY:-edd1c9f034335f136f87ad84b625c8f1}" \
        "${APISIX_ADMIN:-http://localhost:9180}/apisix/admin/routes" | python3 -c "
import json,sys; d=json.load(sys.stdin)
print(sum(1 for r in d['list'] if '$1' in json.dumps(r['value'].get('uris', r['value'].get('uri')))) if isinstance(d.get('list'), list) else 'no route list: ' + json.dumps(d))"
}
check "guard plugin on the route of P" "1" "$(curl -s -H "X-API-KEY: ${APISIX_ADMIN_KEY:-edd1c9f034335f136f87ad84b625c8f1}" \
    "${APISIX_ADMIN:-http://localhost:9180}/apisix/admin/routes" | python3 -c "
import json,sys; d=json.load(sys.stdin)
print(sum(1 for r in d.get('list', []) if '$P' in json.dumps(r['value'].get('uris', r['value'].get('uri'))) and 'ngsi-ld-guard' in r['value'].get('plugins', {})))")"
check "route of P has the label \"Enable data writes\" on (AC-51, D20)" "True" "$(curl -s -H "X-API-KEY: ${APISIX_ADMIN_KEY:-edd1c9f034335f136f87ad84b625c8f1}" \
    "${APISIX_ADMIN:-http://localhost:9180}/apisix/admin/routes" | python3 -c "
import json,sys; d=json.load(sys.stdin)
print(any(r['value'].get('labels', {}).get('civitas-ngsild-writes-enabled') == 'true' for r in d.get('list', []) if '$P' in json.dumps(r['value'].get('uris', r['value'].get('uri')))))")"
check "guard of the route of P has the allowlist of its named API (R-49)" "True" "$(curl -s -H "X-API-KEY: ${APISIX_ADMIN_KEY:-edd1c9f034335f136f87ad84b625c8f1}" \
    "${APISIX_ADMIN:-http://localhost:9180}/apisix/admin/routes" | python3 -c "
import json,sys; d=json.load(sys.stdin)
print(any(r['value'].get('plugins', {}).get('ngsi-ld-guard', {}).get('notification_allowlist') == $ALLOWLIST for r in d.get('list', []) if '$P' in json.dumps(r['value'].get('uris', r['value'].get('uri')))))")"

echo "== 5b. A member name of NGSI-LD as attribute fails the release (D9)"
M_DS=$(mgmt POST /datastructures "{\"name\":\"NGSI-LD lean member name $RUN_ID\",\"description\":\"smoke\",\"assignments\":[]}" | jget 'd["id"]')
M_VERSION=$(mgmt POST "/datastructures/$M_DS/versions" '{"description": "smoke", "modelName": "Reading", "styles": {},
  "model": { "title": "Reading", "type": "object", "properties": {
    "id": { "type": "string", "x-core-primaryKey": true }, "observedAt": { "type": "string", "format": "date-time" } } } }' | jget 'd["id"]')
mgmt POST "/datastructures/$M_DS/versions/$M_VERSION/release" >/dev/null
mgmt POST "/datastructures/$M_DS/release" >/dev/null
M_ELEMENT=$(mgmt GET "/datastructures/$M_DS/versions/$M_VERSION" | jget 'd["modelUrn"]')
M=$(dataset "NGSI-LD lean member name $RUN_ID" false)
mgmt POST "/datasets/$M/datasinks" "{\"dataSinkType\":\"NGSI_LD\",\"configuration\":{\"element\":\"$M_ELEMENT\",\"entityType\":\"Reading\"}}" >/dev/null
api "$M" false
check "named API created without the field has \"Enable data writes\" off (AC-50)" "False" \
    "$(mgmt GET "/datasets/$M" | jget 'd["namedApis"][0]["writesEnabled"]')"
mgmt POST "/datasets/$M/stage" >/dev/null
mgmt POST "/datasets/$M/release" >/dev/null
for _ in $(seq 1 60); do
    [ "$(mgmt GET "/datasets/$M" | jget 'd.get("pendingSagaType") or ""')" = "" ] && break
    sleep 3
done
check "release with the attribute observedAt fails (D9)" "False" \
    "$([ "$(mgmt GET "/datasets/$M" | jget 'd["dataSetStatus"]')" = "AVAILABLE" ] && echo True || echo False)"

PE="urn:ngsi-ld:$TYPE"     # entity IDs of P
WE="urn:ngsi-ld:$TYPE"     # entity IDs of W: the same form, the tenant keeps them apart
entity() { # entity <id> <temperature> [extra attributes]
    echo "{\"id\":\"$1\",\"type\":\"$TYPE\",
      \"temperature\":{\"type\":\"Property\",\"value\":$2,\"observedAt\":\"2026-10-13T11:00:00Z\"}${3:+,$3},
      \"@context\":\"${ECTX:-$CTX}\"}"
}

echo "== 6. API: writes and reads in P"
check "anonymous write denied (open data is read only)" "401" "$(ngsi "$P" POST /entities "$(entity "$PE:x" 1)")"
check "unknown attribute rejected" "400" \
    "$(ngsi "$P" POST /entities "$(entity "$PE:api-1" 1 '"humidity":{"type":"Property","value":3}')" -H "$AUTH")"
check "wrong value type rejected" "400" "$(ngsi "$P" POST /entities "$(entity "$PE:api-1" '"warm"')" -H "$AUTH")"
check "foreign @context rejected" "400" \
    "$(ngsi "$P" POST /entities "{\"id\":\"$PE:api-1\",\"type\":\"$TYPE\",\"@context\":\"https://example.org/ctx.jsonld\"}" -H "$AUTH")"
check "expanded key rejected" "400" \
    "$(ngsi "$P" POST /entities "{\"id\":\"$PE:api-1\",\"type\":\"$TYPE\",\"https://uri.etsi.org/ngsi-ld/default-context/temperature\":{\"type\":\"Property\",\"value\":1},\"@context\":\"$CTX\"}" -H "$AUTH")"
check "valid entity created" "201" "$(ngsi "$P" POST /entities "$(entity "$PE:api-1" 19.5 \
    '"location":{"type":"GeoProperty","value":{"type":"Point","coordinates":[7.6,51.9]}}')" -H "$AUTH")"
check "batch with one invalid entity rejected as a whole" "400" \
    "$(ngsi "$P" POST /entityOperations/upsert "[$(entity "$PE:api-2" 17),{\"id\":\"$PE:bad\",\"type\":\"Other\",\"@context\":\"$CTX\"}]" -H "$AUTH")"
check "valid entity of the rejected batch not stored" "404" "$(scorpio "$P" "/entities/$PE:api-2")"
check "valid batch stored" "201" \
    "$(ngsi "$P" POST /entityOperations/create "[$(entity "$PE:api-2" 17)]" -H "$AUTH")"
check "anonymous read (open data)" "200" "$(ngsi "$P" GET "/entities/$PE:api-1" "" -H "$LINK")"
check "read returns the value" "19.5" "$(jget 'd["temperature"]["value"]' < /tmp/ngsi-body)"
check "context source registrations blocked" "403" "$(ngsi "$P" GET /csourceRegistrations "" -H "$AUTH")"
check "entity map blocked" "403" "$(ngsi "$P" GET /entityMap "" -H "$AUTH")"
check "blocked endpoint for an anonymous client: 401 (AC-12)" "401" "$(ngsi "$P" GET /csourceRegistrations "")"
check "write without @context accepted (AC-43)" "201" \
    "$(ngsi "$P" POST /entities "{\"id\":\"$PE:noctx\",\"type\":\"$TYPE\",\"temperature\":{\"type\":\"Property\",\"value\":3}}" -H "$AUTH")"
check "entity without @context found with the Dataset context (AC-43)" "200" "$(ngsi "$P" GET "/entities/$PE:noctx" "" -H "$LINK" -H "$AUTH")"
check "it has the term of the Data structure" "3" "$(jget 'd["temperature"]["value"]' < /tmp/ngsi-body)"

echo "== 7. Dataset boundary: one tenant per Dataset"
check "entity in W created through the API of W" "201" "$(ngsi "$W" POST /entities "$(ECTX=$CTX_W entity "$WE:1" 5)" -H "$AUTH")"
check "entity only in W created" "201" "$(ngsi "$W" POST /entities "$(ECTX=$CTX_W entity "$WE:w-only" 6)" -H "$AUTH")"
check "anonymous read of private W denied" "401" "$(ngsi "$W" GET "/entities/$WE:1" "" -H "$LINK")"
check "W entity not found through the API of P" "404" "$(ngsi "$P" GET "/entities/$WE:w-only" "" -H "$LINK" -H "$AUTH")"
check "the same ID created in P" "201" "$(ngsi "$P" POST /entities "$(entity "$PE:1" 7)" -H "$AUTH")"
check "P reads its own value" "7" "$(ngsi "$P" GET "/entities/$PE:1" "" -H "$LINK" -H "$AUTH" >/dev/null; jget 'd["temperature"]["value"]' < /tmp/ngsi-body)"
check "W reads its own value" "5" "$(ngsi "$W" GET "/entities/$WE:1" "" -H "$LINK_W" -H "$AUTH" >/dev/null; jget 'd["temperature"]["value"]' < /tmp/ngsi-body)"
check "NGSILD-Tenant of the client is overwritten by the route" "7" \
    "$(ngsi "$P" GET "/entities/$PE:1" "" -H "$LINK" -H "$AUTH" -H "NGSILD-Tenant: $W" >/dev/null; jget 'd["temperature"]["value"]' < /tmp/ngsi-body)"
check "DELETE through P" "204" "$(ngsi "$P" DELETE "/entities/$PE:1" "" -H "$AUTH")"
check "the entity of W with the same ID is untouched" "200" "$(scorpio "$W" "/entities/$WE:1")"
check "query in P does not return W data" "False" \
    "$(ngsi "$P" GET "/entities?type=$TYPE" "" -H "$LINK" -H "$AUTH" >/dev/null; jget "any(e['temperature']['value'] in (5, 6) for e in d if 'temperature' in e)" < /tmp/ngsi-body)"
check "/types of P" "200" "$(ngsi "$P" GET "/types" "" -H "$LINK" -H "$AUTH")"
check "each Dataset has its own schema" "2" \
    "$(psql_ngsild -d ngb -c "SELECT count(*) FROM public.tenant WHERE tenant_id IN ('$P','$W')")"

echo "== 8. Subscriptions"
docker rm -f ngsild-hook >/dev/null 2>&1 || true
docker run -d --name ngsild-hook --network civitas-network --network-alias hook.example.test \
    -e HTTP_PORT=80 mendhak/http-https-echo:31 >/dev/null
sleep 3
sub() { echo "{\"type\":\"Subscription\",${2:-}\"entities\":[{\"type\":\"$TYPE\"}],\"notification\":{\"format\":\"keyValues\",\"endpoint\":{\"uri\":\"$1\",\"accept\":\"application/json\"}},\"@context\":\"$CTX\"}"; }
check "target outside the allowlist rejected" "403" "$(ngsi "$P" POST /subscriptions "$(sub https://evil.example.com/x)" -H "$AUTH")"
check "loopback target rejected" "403" "$(ngsi "$P" POST /subscriptions "$(sub http://127.0.0.1/x)" -H "$AUTH")"
check "subscription with timeInterval rejected" "400" "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/notify '"timeInterval":60,')" -H "$AUTH")"
check "own subscription created" "201" "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/notify)" -H "$AUTH")"
SUB_ID=$(sed -n 's/^[Ll]ocation: .*\/subscriptions\/\([^[:space:]]*\).*/\1/p' /tmp/ngsi-headers | tr -d '\r')
case "$SUB_ID" in "urn:ngsi-ld:Subscription:"*:*) pass "subscription ID holds the owner ($SUB_ID)" ;; *) fail "subscription ID '$SUB_ID'" ;; esac
check "anonymous subscription on open data created" "201" "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/anon)")"
check "anonymous subscription on private W denied" "401" "$(ngsi "$W" POST /subscriptions "$(sub http://hook.example.test/w)")"
check "subscription on W with \"Enable subscriptions\" off: 403 (AC-55)" "403" "$(ngsi "$W" POST /subscriptions "$(sub http://hook.example.test/w)" -H "$AUTH")"
check "anonymous list denied" "401" "$(ngsi "$P" GET /subscriptions "")"
check "manager sees own and anonymous subscriptions of P" "True" \
    "$(ngsi "$P" GET /subscriptions "" -H "$AUTH" >/dev/null; jget "len(d) >= 2 and all(s['id'].startswith('urn:ngsi-ld:Subscription:') for s in d)" < /tmp/ngsi-body)"
check "attribute update" "204" "$(ngsi "$P" PATCH "/entities/$PE:api-1/attrs" \
    "{\"temperature\":{\"type\":\"Property\",\"value\":20.25,\"observedAt\":\"2026-10-13T12:00:00Z\"},\"@context\":\"$CTX\"}" -H "$AUTH")"
received() { case "$(docker logs ngsild-hook 2>&1)" in *"\"path\": \"$1\""*|*"POST $1 "*) echo true ;; *) echo false ;; esac; }
for _ in $(seq 1 15); do
    [ "$(received /notify)" = true ] && [ "$(received /anon)" = true ] && break
    sleep 2
done
check "notification delivered to the owner's target" "true" "$(received /notify)"
check "notification delivered to the anonymous target" "true" "$(received /anon)"
# Q23 (needs the patched Scorpio): the notification announces the public context URL below the
# named API, never an internal or broker URL.
check "notification @context is the public URL below the named API (Q23)" "True" \
    "$(docker logs ngsild-hook 2>&1 | grep -q "jsonldContexts/$CTX_ID" && ! docker logs ngsild-hook 2>&1 | grep -qE 'portal-backend|localhost:9090|/v1/contexts/' && echo True || echo False)"
check "stored jsonldContext is the public URL (Q23)" "$CTX" \
    "$(ngsi "$P" GET "/subscriptions/$SUB_ID" "" -H "$AUTH" >/dev/null; jget 'd.get("jsonldContext")' < /tmp/ngsi-body)"
before=$(docker logs ngsild-hook 2>&1 | grep -c "$WE:1" || true)
ngsi "$W" PATCH "/entities/$WE:1/attrs" "{\"temperature\":{\"type\":\"Property\",\"value\":6},\"@context\":\"$CTX_W\"}" -H "$AUTH" >/dev/null
sleep 5
check "no notification of P subscriptions for a change in W" "$before" "$(docker logs ngsild-hook 2>&1 | grep -c "$WE:1" || true)"

echo "== 8b. No limit on the number of anonymous subscriptions (Q18, AC-44)"
for i in 2 3 4 5; do
    check "anonymous subscription $i created (no number limit)" "201" "$(ngsi "$P" POST /subscriptions "$(sub "http://hook.example.test/anon$i")")"
done

echo "== 8c. Logged-in clients without rights (F-13)"
NONE_TOKEN=$(user_token "smoke-none-$RUN_ID@civitas.local")
READER_TOKEN=$(user_token "smoke-reader-$RUN_ID@civitas.local" "Local Data Consumers")
[ -n "$NONE_TOKEN" ] && [ -n "$READER_TOKEN" ] && pass "two more users with tokens" || fail "test users"
check "user without Permission cannot read private W (AC-8)" "403" \
    "$(ngsi "$W" GET "/entities/$WE:1" "" -H "$LINK" -H "Authorization: Bearer $NONE_TOKEN")"
check "reader can read P" "200" "$(ngsi "$P" GET "/entities/$PE:api-1" "" -H "$LINK" -H "Authorization: Bearer $READER_TOKEN")"
check "reader cannot create (AC-15)" "403" \
    "$(ngsi "$P" POST /entities "$(entity "$PE:reader" 1)" -H "Authorization: Bearer $READER_TOKEN")"
check "reader cannot read the subscription of another client (AC-25)" "404" \
    "$(ngsi "$P" GET "/subscriptions/$SUB_ID" "" -H "Authorization: Bearer $READER_TOKEN")"
check "reader does not see it in the list (AC-25)" "False" \
    "$(ngsi "$P" GET /subscriptions "" -H "Authorization: Bearer $READER_TOKEN" >/dev/null; jget "'$SUB_ID' in [s['id'] for s in d]" < /tmp/ngsi-body)"
check "reader without the manager Permission cannot delete it (AC-27)" "404" \
    "$(ngsi "$P" DELETE "/subscriptions/$SUB_ID" "" -H "Authorization: Bearer $READER_TOKEN")"
check "the subscription still exists" "200" "$(scorpio "$P" "/subscriptions/$SUB_ID")"

echo "== 9. Temporal API (history on in the dev environment)"
# Scorpio records the history asynchronously (spec D-d): wait until both values are there.
VALUES=""
for _ in $(seq 1 12); do
    CODE=$(ngsi "$P" GET "/temporal/entities/$PE:api-1?options=temporalValues&attrs=temperature" "" -H "$LINK")
    VALUES=$(jget 'len(d["temperature"]["values"])' < /tmp/ngsi-body 2>/dev/null || true)
    [ "$VALUES" = "2" ] && break
    sleep 5
done
check "Temporal API (anonymous, open data)" "200" "$CODE"
check "Temporal API returns both temperature values" "2" "$VALUES"
check "history of W invisible through P" "404" "$(ngsi "$P" GET "/temporal/entities/$WE:w-only" "" -H "$LINK" -H "$AUTH")"

echo "== 10. Pipeline write (SQL -> PutNgsiLdEntity), runs every 5 minutes"
FOUND=""
for _ in $(seq 1 40); do
    ngsi "$P" GET "/entities/$PE:station-1" "" -H "$LINK" >/dev/null
    FOUND=$(jget 'd.get("temperature", {}).get("value", "")' < /tmp/ngsi-body 2>/dev/null || true)
    [ -n "$FOUND" ] && break
    sleep 10
done
check "entity from the SQL pipeline" "21.5" "$FOUND"
LOCATION=""
for _ in $(seq 1 40); do
    ngsi "$P" GET "/entities/$PE:station-1" "" -H "$LINK" >/dev/null
    LOCATION=$(jget 'str(d.get("location", {}).get("value", {}).get("coordinates", ""))' < /tmp/ngsi-body 2>/dev/null || true)
    [ -n "$LOCATION" ] && break
    sleep 10
done
check "second Pipeline added the location to the same entity (AC-46)" "[7.62, 51.96]" "$LOCATION"
check "the measurements of the first Pipeline are still there (AC-46)" "21.5" "$(jget 'd.get("temperature", {}).get("value", "")' < /tmp/ngsi-body)"

echo "== 11. Unrelease keeps the subscriptions of P; no change, no notification"
check "P READY after unrelease" "READY" "$(unrelease "$P")"
check "folder of P removed from the context backend after unrelease (D11)" "404" "$(ctx_read "/$P/$CTX_ID")"
check "folder of W kept on the context backend" "200" "$(ctx_read "/$W/$CTX_ID")"
check "NGSI-LD route of P removed" "0" "$(routes_of "$P")"
check "data of P kept in Scorpio" "200" "$(scorpio "$P" "/entities/$PE:api-1")"
check "own subscription kept and active" "True" \
    "$(scorpio "$P" "/subscriptions/$SUB_ID" >/dev/null; jget 'd.get("isActive", True)' < /tmp/scorpio-body)"
MARK=$(docker logs ngsild-hook 2>&1 | wc -l)
sleep 10
check "no notification while P is not released" "0" "$(docker logs ngsild-hook 2>&1 | tail -n +"$((MARK + 1))" | grep -c "$PE:" || true)"

echo "== 11b. Release again: the subscriptions work without a change"
check "P AVAILABLE again" "AVAILABLE" "$(release "$P")"
check "folder of P on the context backend again after release (D11)" "200" "$(ctx_read "/$P/$CTX_ID")"
check "own subscription readable through the API" "200" "$(ngsi "$P" GET "/subscriptions/$SUB_ID" "" -H "$AUTH")"
ngsi "$P" PATCH "/entities/$PE:api-1/attrs" \
    "{\"temperature\":{\"type\":\"Property\",\"value\":23.75},\"@context\":\"$CTX\"}" -H "$AUTH" >/dev/null
NEW=""
for _ in $(seq 1 15); do
    NEW=$(docker logs ngsild-hook 2>&1 | tail -n +"$((MARK + 1))")
    case "$NEW" in *23.75*) break ;; esac
    sleep 2
done
check "notification after the release again, with the short attribute names (Q23)" "True" \
    "$(case "$NEW" in *23.75*) case "$NEW" in *"#temperature"*) echo False ;; *) echo True ;; esac ;; *) echo False ;; esac)"
check "P READY after unrelease" "READY" "$(unrelease "$P")"

echo "== 11c. Allowlist, slug, \"Enable subscriptions\" and \"Enable data writes\" of P (AC-55, AC-56, AC-50)"
# T-5: a named API changes only in DRAFT (DataSetMutationGuard). After the unrelease the Dataset is
# READY: unstage it first, and check that the PATCH is accepted.
switch() { # switch <dataset> <subscriptionsEnabled> <writesEnabled> [allowlist] [slug]
    check "$1 back to DRAFT" "200" "$(mgmt_code POST "/datasets/$1/unstage")"
    check "named API of $1: subscriptions $2, data writes $3" "200" \
        "$(mgmt_code PATCH "/datasets/$1" "{\"namedApis\":[{\"name\":\"NGSI-LD\",\"slug\":\"${5:-ngsi-ld}\",\"standard\":\"NGSI_LD\",\"version\":\"1.9\",\"subscriptionsEnabled\":$2,\"writesEnabled\":$3,\"notificationAllowlist\":${4:-$ALLOWLIST}}]}")"
}
# The allowlist keeps only the target of the own subscription: the release deletes the
# subscriptions to the other targets, the anonymous ones of section 8.
switch "$P" true true '["http://hook.example.test/notify"]'
check "second NGSI-LD API of P rejected" "400" \
    "$(mgmt_code PATCH "/datasets/$P" "{\"namedApis\":[{\"name\":\"NGSI-LD\",\"slug\":\"ngsi-ld\",\"standard\":\"NGSI_LD\",\"notificationAllowlist\":$ALLOWLIST},{\"name\":\"Partner\",\"slug\":\"partner\",\"standard\":\"NGSI_LD\",\"notificationAllowlist\":$ALLOWLIST}]}")"
check "P AVAILABLE with a smaller allowlist" "AVAILABLE" "$(release "$P")"
check "subscriptions to targets outside the allowlist deleted at the release" "[\"$SUB_ID\"]" \
    "$(scorpio "$P" "/subscriptions?limit=1000" >/dev/null; jget "json.dumps([s['id'] for s in d])" < /tmp/scorpio-body)"
check "P READY after unrelease" "READY" "$(unrelease "$P")"
switch "$P" false false
check "P AVAILABLE with subscriptions and data writes off" "AVAILABLE" "$(release "$P")"
check "subscriptions of P deleted when \"Enable subscriptions\" is off (AC-56)" "0" \
    "$(scorpio "$P" "/subscriptions?limit=1000" >/dev/null; jget "len(d)" < /tmp/scorpio-body)"
check "write with DATASET_PAYLOAD_CREATE and \"Enable data writes\" off: 403 (AC-50)" "403" \
    "$(ngsi "$P" POST /entities "$(entity "$PE:writes-off" 1)" -H "$AUTH")"
check "batch upsert with \"Enable data writes\" off: 403 (AC-50)" "403" \
    "$(ngsi "$P" POST /entityOperations/upsert "[$(entity "$PE:writes-off" 1)]" -H "$AUTH")"
check "attribute update with \"Enable data writes\" off: 403 (AC-50)" "403" \
    "$(ngsi "$P" PATCH "/entities/$PE:api-1/attrs" "{\"temperature\":{\"type\":\"Property\",\"value\":1},\"@context\":\"$CTX\"}" -H "$AUTH")"
check "no entity stored with the switch off (AC-50)" "404" "$(scorpio "$P" "/entities/$PE:writes-off")"
check "read with \"Enable data writes\" off still works (AC-50)" "200" "$(ngsi "$P" GET "/entities/$PE:api-1" "" -H "$LINK")"
check "anonymous subscription on open P with the switch off: 401 (AC-55)" "401" \
    "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/off)")"
check "subscription with the switch off: 403 (AC-55)" "403" \
    "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/off)" -H "$AUTH")"
check "P READY after unrelease" "READY" "$(unrelease "$P")"
switch "$P" true true
check "P AVAILABLE with subscriptions and data writes on" "AVAILABLE" "$(release "$P")"
check "subscription again with the switch on (AC-55)" "201" \
    "$(ngsi "$P" POST /subscriptions "$(sub http://hook.example.test/on)" -H "$AUTH")"
check "broker lists the subscriptions with the jsonldContext of the API" "True" \
    "$(scorpio "$P" "/subscriptions?limit=1000" >/dev/null; jget "len(d) > 0 and all('/$P/ngsi-ld/ngsi-ld/' in s.get('jsonldContext', '') for s in d)" < /tmp/scorpio-body)"
check "P READY after unrelease" "READY" "$(unrelease "$P")"
# A new slug removes the API the subscriptions were made through: the release deletes them.
switch "$P" true true "$ALLOWLIST" ngsi-ld-2
check "P AVAILABLE with another slug" "AVAILABLE" "$(release "$P")"
check "subscriptions made through the old slug deleted at the release" "0" \
    "$(scorpio "$P" "/subscriptions?limit=1000" >/dev/null; jget "len(d)" < /tmp/scorpio-body)"
check "P READY after unrelease" "READY" "$(unrelease "$P")"

if [ "${KEEP:-false}" != "true" ]; then
    echo "== 12. Delete P"
    mgmt DELETE "/datasets/$P" >/dev/null
    for _ in $(seq 1 30); do
        [ "$(scorpio "$P" "/entities/$PE:api-1")" = "404" ] && break
        sleep 3
    done
    check "entities of P deleted" "404" "$(scorpio "$P" "/entities/$PE:api-1")"
    check "subscriptions of P deleted" "0" \
        "$(scorpio "$P" "/subscriptions?limit=1000" >/dev/null; jget "len(d)" < /tmp/scorpio-body)"
    check "entity of W untouched" "200" "$(scorpio "$W" "/entities/$WE:1")"
    check "no folder of P on the context backend after delete" "404" "$(ctx_read "/$P/$CTX_ID")"
    unrelease "$W" >/dev/null
    check "folder of W removed from the context backend after unrelease (D11)" "404" "$(ctx_read "/$W/$CTX_ID")"
    mgmt DELETE "/datasets/$W" >/dev/null
    mgmt DELETE "/datasets/$M" >/dev/null
fi
docker rm -f ngsild-hook >/dev/null 2>&1 || true

echo
if [ "$FAILURES" -eq 0 ]; then echo "ALL CHECKS PASSED"; else echo "$FAILURES CHECK(S) FAILED"; exit 1; fi
