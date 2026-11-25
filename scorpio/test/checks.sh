#!/usr/bin/env bash
# Checks of the broker image, run by run.sh in a container on the network of the test stack:
#   checks.sh before   all checks; leaves a subscription for the restart
#   checks.sh dropped  drops and damages tenant schemas while Scorpio runs (psql as the database administrator)
#   checks.sh after    after the restart of Scorpio: the subscription still notifies
# Each tenant stands for one Dataset (the gateway sets NGSILD-Tenant from the route). The empty tenant ""
# is the default tenant (no header), which no client reaches through the gateway.
set -uo pipefail

PHASE=${1:?before, dropped or after}
RUN=${RUN_ID:?}
SCORPIO=http://scorpio:9090
WIREMOCK=http://wiremock:8080
# The context document of the requests (the internal URL, as the gateway sets it) and the public URL
# that the client gives as jsonldContext of a subscription. Scorpio never loads the public URL
# (patch 0001); it does not resolve here.
CTX_INTERNAL="$WIREMOCK/contexts/parking.jsonld"
CTX_PUBLIC="https://contexts.example.org/$RUN/parking.jsonld"
TENANT_A="image-test-a-$RUN"
TENANT_B="image-test-b-$RUN"
TENANT_PAGES="image-test-pages-$RUN"
TENANT_HISTORY="image-test-history-$RUN"
TENANT_DROP="image-test-drop-$RUN"
TENANT_DROP_WRITE="image-test-drop-write-$RUN"
TENANT_DROP_HISTORY="image-test-drop-history-$RUN"
TENANT_HALF="image-test-half-$RUN"
SUB="urn:ngsi-ld:Subscription:image-test-$RUN"
WATCHED="urn:ngsi-ld:ParkingSpot:watched-$RUN"
FAILURES=0
MARKERS=0

# sql <psql arguments>: the database of Scorpio, as the administrator (PG* variables of docker-compose.yml).
sql() { psql -qtA -v ON_ERROR_STOP=1 "$@"; }
schema_of() { # schema_of <tenant>: the schema of the tenant (patch 0002)
    printf 'ngb_%s' "$(printf '%s' "$1" | sha256sum | cut -c1-32)"
}
schema_count() { # schema_count <tenant>...: how many of the schemas of the tenants exist
    local names=() t
    for t in "$@"; do names+=("'$(schema_of "$t")'"); done
    sql -c "SELECT count(*) FROM pg_namespace WHERE nspname IN ($(IFS=,; echo "${names[*]}"))"
}

pass() { echo "  PASS  $*"; }
fail() { echo "  FAIL  $*"; FAILURES=$((FAILURES + 1)); }
check() { # check <description> <expected> <actual>
    if [ "$2" = "$3" ]; then pass "$1"; else fail "$1 (expected '$2', got '$3')"; fi
}

# ld <tenant> <method> <path> [body]: NGSI-LD request; prints the status, the body is in /tmp/body.
ld() {
    local args=(-s -o /tmp/body -w '%{http_code}' -X "$2" -H 'Accept: application/json'
        -H "Link: <$CTX_INTERNAL>; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"")
    if [ -n "$1" ]; then
        args+=(-H "NGSILD-Tenant: $1")
    fi
    if [ -n "${4-}" ]; then
        args+=(-H 'Content-Type: application/json' --data "$4")
    fi
    curl "${args[@]}" "$SCORPIO/ngsi-ld/v1$3"
}

spot() { # spot <id> <occupancy> <hour of observedAt>
    printf '{"id":"%s","type":"ParkingSpot","occupancy":{"type":"Property","value":%s,"observedAt":"2026-01-01T%02d:00:00Z"},"floor":{"type":"Property","value":"B1","observedAt":"2026-01-01T00:00:00Z"}}' \
        "$1" "$2" "$3"
}
occupancy() { # occupancy <value> <hour of observedAt>
    printf '{"occupancy":{"type":"Property","value":%s,"observedAt":"2026-01-01T%02d:00:00Z"}}' "$1" "$2"
}
located() { # located <occupancy> <longitude> <hour of observedAt>: occupancy and location, as attributes
    printf '"occupancy":{"type":"Property","value":%s,"observedAt":"2026-01-01T%02d:00:00Z"},"location":{"type":"GeoProperty","value":{"type":"Point","coordinates":[%s,53]},"observedAt":"2026-01-01T%02d:00:00Z"}' \
        "$1" "$3" "$2" "$3"
}
stop_place() { # stop_place <id> <label>
    printf '{"id":"%s","type":"StopPlace","label":{"type":"Property","value":"%s"}}' "$1" "$2"
}
quay() { # quay <id> <id of the stop place>; a join follows a relationship only when it has an objectType
    printf '{"id":"%s","type":"Quay","refStopPlace":{"type":"Relationship","object":"%s","objectType":"StopPlace"}}' "$1" "$2"
}

# The current value of occupancy: "<status> <value>".
current() {
    local code
    code=$(ld "$1" GET "/entities/$2")
    echo "$code $(jq -r '.occupancy.value // empty' /tmp/body 2>/dev/null)"
}

# joined <tenant> <id> <join>: "<status> <entities>"; the entities of the response, also the inline
# ones, as id or id=label, in the order of the response.
joined() {
    local code
    code=$(ld "$1" GET "/entities/$2?join=$3")
    echo "$code $(jq -r '[.. | objects | select(has("id") and has("type"))
        | .id + (if .label then "=" + .label.value else "" end)] | join(" ")' /tmp/body)"
}

# history <tenant> <id> <attribute>: the values of the attribute in the history, by observedAt and
# comma-separated; empty when the history has no value of it; the status when it is not 200.
history() {
    local code
    code=$(ld "$1" GET "/temporal/entities/$2")
    if [ "$code" != 200 ]; then
        echo "$code"
        return
    fi
    jq -r --arg a "$3" '[(.[$a] // []) | if type == "array" then .[] else . end
        | {at: .observedAt, v: (.value | tostring)}] | sort_by(.at) | map(.v) | join(",")' /tmp/body
}

# wait_history <tenant> <id> <attribute> <expected>: waits up to 20 s for the expected history and
# prints the last one read.
wait_history() {
    local got
    for _ in $(seq 1 20); do
        got=$(history "$1" "$2" "$3")
        [ "$got" = "$4" ] && break
        sleep 1
    done
    echo "$got"
}

# flushed <tenant>: waits until the history holds every write of the tenant made so far. It writes a
# marker entity and waits for its history: the broker writes the history of a tenant in order.
flushed() {
    MARKERS=$((MARKERS + 1))
    local marker="urn:ngsi-ld:ParkingSpot:marker-$RUN-$MARKERS"
    ld "$1" POST /entities "$(spot "$marker" 0 0)" >/dev/null
    for _ in $(seq 1 30); do
        [ "$(ld "$1" GET "/temporal/entities/$marker")" = 200 ] && return
        sleep 1
    done
    fail "history of tenant $1 not written within 30 s"
}

# notification_link <value> <seconds>: the Link header of the notification for the occupancy value;
# empty when none arrived in time.
notification_link() {
    local link
    for _ in $(seq 1 "$2"); do
        link=$(curl -s "$WIREMOCK/__admin/requests" | jq -r --arg url "/notify/$RUN" --argjson v "$1" '
            [.requests[] | .request | select(.url == $url)
             | select((.body | fromjson | .data[0].occupancy.value) == $v)
             | (.headers | to_entries[] | select(.key | ascii_downcase == "link") | .value)] | first // empty')
        if [ -n "$link" ]; then
            echo "$link"
            return
        fi
        sleep 1
    done
}

check_notification() { # check_notification <description> <occupancy value> <seconds to wait>
    local link
    link=$(notification_link "$2" "$3")
    check "$1: a notification arrives" "true" "$([ -n "$link" ] && echo true || echo false)"
    case "$link" in
        *"<$CTX_PUBLIC>"*) pass "$1: the notification carries the public context URL" ;;
        *) fail "$1: the notification carries the public context URL (Link: '$link')" ;;
    esac
}

wait_ready() {
    for _ in $(seq 1 120); do
        [ "$(curl -s -o /dev/null -w '%{http_code}' "$SCORPIO/q/health/ready")" = 200 ] && return
        sleep 2
    done
    echo "Scorpio is not ready after 240 s"
    exit 1
}

# wait_history_live: waits until a write reaches the history. On its first start, Scorpio reads its
# Kafka topic of entity changes only from the moment it is assigned the topic, which can be after it
# reports ready; the changes before are not in the history and send no notification.
wait_history_live() {
    local tenant="image-test-warmup-$RUN" i j code
    for i in $(seq 1 60); do
        code=$(ld "$tenant" POST /entities "$(spot "urn:ngsi-ld:ParkingSpot:warmup-$RUN-$i" 0 0)")
        if [ "$code" != 201 ]; then
            echo "A write failed with $code: $(cat /tmp/body)"
            exit 1
        fi
        sleep 2
        for ((j = i > 5 ? i - 5 : 1; j <= i; j++)); do
            [ "$(ld "$tenant" GET "/temporal/entities/urn:ngsi-ld:ParkingSpot:warmup-$RUN-$j")" = 200 ] && return
        done
    done
    echo "No write reached the history within 120 s"
    exit 1
}

stubs() {
    local ctx
    ctx='{"@context":{"ParkingSpot":"https://example.org/parking#ParkingSpot","occupancy":"https://example.org/parking#occupancy","floor":"https://example.org/parking#floor","StopPlace":"https://example.org/transit#StopPlace","Quay":"https://example.org/transit#Quay","refStopPlace":"https://example.org/transit#refStopPlace","label":"https://example.org/transit#label"}}'
    jq -nc --arg body "$ctx" '{request: {method: "GET", url: "/contexts/parking.jsonld"},
        response: {status: 200, headers: {"Content-Type": "application/ld+json"}, body: $body}}' |
        curl -sf -o /dev/null -X POST -H 'Content-Type: application/json' --data @- "$WIREMOCK/__admin/mappings"
    curl -sf -o /dev/null -X POST -H 'Content-Type: application/json' "$WIREMOCK/__admin/mappings" \
        --data '{"request":{"method":"POST","urlPathPattern":"/notify/.*"},"response":{"status":200}}'
}

isolation() {
    echo "== The same entity ID in two tenants"
    local id="urn:ngsi-ld:ParkingSpot:same-$RUN"
    check "create in tenant A" 201 "$(ld "$TENANT_A" POST /entities "$(spot "$id" 1 1)")"
    check "create of the same ID in tenant B" 201 "$(ld "$TENANT_B" POST /entities "$(spot "$id" 2 1)")"
    check "tenant A reads its value" "200 1" "$(current "$TENANT_A" "$id")"
    check "tenant B reads its value" "200 2" "$(current "$TENANT_B" "$id")"
    check "a query of tenant A finds only its entity" "1 1" \
        "$(ld "$TENANT_A" GET "/entities?id=$id" >/dev/null; jq -r '"\(length) \(.[0].occupancy.value)"' /tmp/body)"
    check "delete in tenant A" 204 "$(ld "$TENANT_A" DELETE "/entities/$id")"
    check "tenant A no longer has the entity" 404 "$(ld "$TENANT_A" GET "/entities/$id")"
    check "tenant B keeps the entity" "200 2" "$(current "$TENANT_B" "$id")"
    flushed "$TENANT_A"
    check "tenant B keeps the history" "2" "$(wait_history "$TENANT_B" "$id" occupancy "2")"
}

joins() {
    echo "== A join reads only entities of the tenant of the request"
    local same="urn:ngsi-ld:StopPlace:same-$RUN" only_a="urn:ngsi-ld:StopPlace:only-a-$RUN"
    local quay_a="urn:ngsi-ld:Quay:a-$RUN" quay_b="urn:ngsi-ld:Quay:b-$RUN" join
    check "create the stop place in tenant A" 201 "$(ld "$TENANT_A" POST /entities "$(stop_place "$same" in-a)")"
    check "create the same stop place ID in tenant B" 201 "$(ld "$TENANT_B" POST /entities "$(stop_place "$same" in-b)")"
    check "create a stop place only in tenant A" 201 "$(ld "$TENANT_A" POST /entities "$(stop_place "$only_a" in-a)")"
    check "create in tenant A a quay of the stop place" 201 "$(ld "$TENANT_A" POST /entities "$(quay "$quay_a" "$same")")"
    check "create in tenant B a quay of the stop place of tenant A only" 201 \
        "$(ld "$TENANT_B" POST /entities "$(quay "$quay_b" "$only_a")")"
    for join in inline flat; do
        check "join=$join in tenant A returns the stop place of tenant A" "200 $quay_a $same=in-a" \
            "$(joined "$TENANT_A" "$quay_a" "$join")"
        check "join=$join in tenant B returns no entity of tenant A" "200 $quay_b" "$(joined "$TENANT_B" "$quay_b" "$join")"
    done
}

subscription() {
    echo "== Subscription with the public context URL"
    local body
    body=$(jq -nc --arg id "$SUB" --arg uri "$WIREMOCK/notify/$RUN" --arg ctx "$CTX_PUBLIC" '{id: $id,
        type: "Subscription", entities: [{type: "ParkingSpot"}], watchedAttributes: ["occupancy"],
        notification: {endpoint: {uri: $uri, accept: "application/json"}}, jsonldContext: $ctx}')
    check "create the subscription" 201 "$(ld "$TENANT_A" POST /subscriptions "$body")"
    check "create the watched entity" 201 "$(ld "$TENANT_A" POST /entities "$(spot "$WATCHED" 1 1)")"
    check "update the watched entity" 204 "$(ld "$TENANT_A" PATCH "/entities/$WATCHED/attrs" "$(occupancy 5 5)")"
    check_notification "before the restart" 5 30
}

subscription_after_restart() {
    echo "== Subscription after the restart"
    check "the subscription is kept, with the public context URL" "200 $CTX_PUBLIC" \
        "$(code=$(ld "$TENANT_A" GET "/subscriptions/$SUB"); echo "$code $(jq -r '.jsonldContext // empty' /tmp/body)")"
    check "update the watched entity" 204 "$(ld "$TENANT_A" PATCH "/entities/$WATCHED/attrs" "$(occupancy 7 7)")"
    # Scorpio stops slower than the stop timeout, so its Kafka consumer does not leave the group: the
    # new one reads the topic only after the session of the old one has ended (45 s). Nothing is lost.
    check_notification "after the restart" 7 120
}

paging() {
    echo "== Paged read, sorted by ID"
    # Without orderBy, Scorpio sorts by the creation time only, which the entities of one batch write
    # share; a client that pages sorts by ID.
    local total=1000 page=100 ids
    ids=$(jq -nc --argjson n "$total" --arg run "$RUN" '[range($n) | {id: "urn:ngsi-ld:ParkingSpot:page-\($run)-\(.)",
        type: "ParkingSpot", occupancy: {type: "Property", value: .}}]')
    check "batch create of $total entities" 201 "$(ld "$TENANT_PAGES" POST /entityOperations/create "$ids")"
    : > /tmp/ids
    for ((offset = 0; offset < total + page; offset += page)); do
        ld "$TENANT_PAGES" GET "/entities?type=ParkingSpot&limit=$page&offset=$offset&orderBy=id" >/dev/null
        jq -r '.[].id' /tmp/body >> /tmp/ids
    done
    check "the pages hold every entity once" "$total $total" "$(wc -l < /tmp/ids | tr -d ' ') $(sort -u /tmp/ids | wc -l | tr -d ' ')"
}

history_early_updates() {
    echo "== History: two updates right after the create, 20 tries within 2 s"
    local fast=() ok=0 i id codes started took
    # A try whose writes take 2 s or more does not count, as it does not test the first 2 s.
    for ((i = 1; ${#fast[@]} < 20 && i <= 40; i++)); do
        id="urn:ngsi-ld:ParkingSpot:early-$RUN-$i"
        started=${EPOCHREALTIME/./}
        codes="$(ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)")"
        codes="$codes $(ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs" "$(occupancy 2 2)")"
        codes="$codes $(ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs" "$(occupancy 3 3)")"
        took=$(((${EPOCHREALTIME/./} - started) / 1000))
        if [ "$codes" = "201 204 204" ] && [ "$took" -lt 2000 ]; then
            fast+=("$id")
        else
            echo "        try $i: writes $codes in $took ms, not counted"
        fi
    done
    flushed "$TENANT_HISTORY"
    for id in "${fast[@]}"; do
        if [ "$(history "$TENANT_HISTORY" "$id" occupancy)" = "1,2,3" ]; then
            ok=$((ok + 1))
        else
            echo "        $id: history '$(history "$TENANT_HISTORY" "$id" occupancy)'"
        fi
    done
    check "tries within 2 s with all three values in the history" 20 "$ok"
}

history_delete() {
    echo "== History: delete"
    local id="urn:ngsi-ld:ParkingSpot:delete-$RUN"
    ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)" >/dev/null
    check "history before the delete" "1" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1")"
    check "delete the entity" 204 "$(ld "$TENANT_HISTORY" DELETE "/entities/$id")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API answers 404 after the delete" 404 "$(ld "$TENANT_HISTORY" GET "/temporal/entities/$id")"

    id="urn:ngsi-ld:ParkingSpot:delete-early-$RUN"
    ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)" >/dev/null
    check "delete the entity right after its create" 204 "$(ld "$TENANT_HISTORY" DELETE "/entities/$id")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API answers 404 after a delete right after the create" 404 \
        "$(ld "$TENANT_HISTORY" GET "/temporal/entities/$id")"

    local batch=("urn:ngsi-ld:ParkingSpot:batch-$RUN-1" "urn:ngsi-ld:ParkingSpot:batch-$RUN-2" "urn:ngsi-ld:ParkingSpot:batch-$RUN-3")
    check "batch create" 201 "$(ld "$TENANT_HISTORY" POST /entityOperations/create \
        "[$(spot "${batch[0]}" 1 1),$(spot "${batch[1]}" 1 1),$(spot "${batch[2]}" 1 1)]")"
    flushed "$TENANT_HISTORY"
    check "history of the batch before the delete" "1 1 1" \
        "$(for b in "${batch[@]}"; do history "$TENANT_HISTORY" "$b" occupancy; echo; done | xargs)"
    check "batch delete" 204 "$(ld "$TENANT_HISTORY" POST /entityOperations/delete \
        "$(printf '%s\n' "${batch[@]}" | jq -R . | jq -sc .)")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API answers 404 for each entity of a batch delete" "404 404 404" \
        "$(for b in "${batch[@]}"; do ld "$TENANT_HISTORY" GET "/temporal/entities/$b"; echo; done | xargs)"
}

history_failed_write() {
    echo "== History: a failed write of one entity keeps the updates of the others"
    local broken="urn:ngsi-ld:ParkingSpot:broken-$RUN" other="urn:ngsi-ld:ParkingSpot:other-$RUN"
    ld "$TENANT_HISTORY" POST /entities "{\"id\":\"$broken\",\"type\":\"ParkingSpot\",$(located 1 9 1)}" >/dev/null
    ld "$TENANT_HISTORY" POST /entities "$(spot "$other" 1 1)" >/dev/null
    flushed "$TENANT_HISTORY"
    # Without its history entity and without the entity, the next update of the entity fails in the
    # history. Both updates go into one batch, which writes the values with a location last; run.sh finds
    # it in the log.
    check "delete the history of one entity through the Temporal API" 204 \
        "$(ld "$TENANT_HISTORY" DELETE "/temporal/entities/$broken")"
    check "update both entities, then delete the one without history" "204 204 204" "$(
        ld "$TENANT_HISTORY" PATCH "/entities/$broken/attrs" "{$(located 2 10 2)}") $(
        ld "$TENANT_HISTORY" PATCH "/entities/$other/attrs" "$(occupancy 2 2)") $(
        ld "$TENANT_HISTORY" DELETE "/entities/$broken")"
    flushed "$TENANT_HISTORY"
    check "the entity without history entity gets no history" 404 "$(ld "$TENANT_HISTORY" GET "/temporal/entities/$broken")"
    check "the update of the other entity is in the history, once" "1,2" "$(history "$TENANT_HISTORY" "$other" occupancy)"
}

history_missing_entity() {
    echo "== History: an update adds a missing history entity"
    local id="urn:ngsi-ld:ParkingSpot:missing-$RUN"
    ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)" >/dev/null
    check "history before its delete" "1" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1")"
    # As after a stop of Scorpio that lost the create from the history buffer.
    check "delete the history through the Temporal API" 204 "$(ld "$TENANT_HISTORY" DELETE "/temporal/entities/$id")"
    check "update the attributes" 204 "$(ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs" "$(occupancy 2 2)")"
    flushed "$TENANT_HISTORY"
    check "the history holds the update" "2" "$(history "$TENANT_HISTORY" "$id" occupancy)"
    check "delete the history again" 204 "$(ld "$TENANT_HISTORY" DELETE "/temporal/entities/$id")"
    check "update one attribute" 204 "$(ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs/occupancy" \
        '{"type":"Property","value":3,"observedAt":"2026-01-01T03:00:00Z"}')"
    flushed "$TENANT_HISTORY"
    check "the history holds the update of one attribute" "3" "$(history "$TENANT_HISTORY" "$id" occupancy)"
}

history_write_kinds() {
    echo "== History: every kind of write"
    local id="urn:ngsi-ld:ParkingSpot:kinds-$RUN"
    check "create" 201 "$(ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)")"
    check "upsert with options=update" 204 \
        "$(ld "$TENANT_HISTORY" POST "/entityOperations/upsert?options=update" "[$(spot "$id" 2 2)]")"
    check "append attributes" 204 "$(ld "$TENANT_HISTORY" POST "/entities/$id/attrs" "$(occupancy 3 3)")"
    check "update one attribute" 204 "$(ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs/occupancy" \
        '{"type":"Property","value":4,"observedAt":"2026-01-01T04:00:00Z"}')"
    # Scorpio takes the replace of one attribute only with the attribute name in the body.
    check "replace one attribute" 204 "$(ld "$TENANT_HISTORY" PUT "/entities/$id/attrs/occupancy" "$(occupancy 5 5)")"
    check "merge patch with a value" 204 "$(ld "$TENANT_HISTORY" PATCH "/entities/$id" "$(occupancy 6 6)")"
    check "replace the entity" 204 "$(ld "$TENANT_HISTORY" PUT "/entities/$id" "$(spot "$id" 7 7)")"
    flushed "$TENANT_HISTORY"
    check "the history holds every value" "1,2,3,4,5,6,7" "$(history "$TENANT_HISTORY" "$id" occupancy)"
}

history_attribute_delete() {
    echo "== History: attribute delete and merge patch"
    local id="urn:ngsi-ld:ParkingSpot:attr-$RUN"
    ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)" >/dev/null
    ld "$TENANT_HISTORY" PATCH "/entities/$id/attrs" "$(occupancy 2 2)" >/dev/null
    check "history before the attribute delete" "1,2" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1,2")"
    check "delete the attribute" 204 "$(ld "$TENANT_HISTORY" DELETE "/entities/$id/attrs/occupancy")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API shows no value of the deleted attribute" "" "$(history "$TENANT_HISTORY" "$id" occupancy)"
    check "the Temporal API keeps the other attribute" "B1" "$(history "$TENANT_HISTORY" "$id" floor)"

    id="urn:ngsi-ld:ParkingSpot:merge-$RUN"
    ld "$TENANT_HISTORY" POST /entities "$(spot "$id" 1 1)" >/dev/null
    check "history before the merge patch" "1" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1")"
    check "merge patch with null for the attribute" 204 \
        "$(ld "$TENANT_HISTORY" PATCH "/entities/$id" '{"occupancy":{"type":"Property","value":"urn:ngsi-ld:null"}}')"
    flushed "$TENANT_HISTORY"
    check "the Temporal API shows no value of the attribute deleted by merge patch" "" \
        "$(history "$TENANT_HISTORY" "$id" occupancy)"

    id="urn:ngsi-ld:ParkingSpot:dataset-$RUN"
    ld "$TENANT_HISTORY" POST /entities "{\"id\":\"$id\",\"type\":\"ParkingSpot\",\"occupancy\":[{\"type\":\"Property\",\"value\":1,\"observedAt\":\"2026-01-01T01:00:00Z\"},{\"type\":\"Property\",\"value\":7,\"datasetId\":\"urn:ngsi-ld:Dataset:second\",\"observedAt\":\"2026-01-01T02:00:00Z\"}]}" >/dev/null
    check "history of both instances of the attribute" "1,7" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1,7")"
    check "delete the instance of one datasetId" 204 \
        "$(ld "$TENANT_HISTORY" DELETE "/entities/$id/attrs/occupancy?datasetId=urn:ngsi-ld:Dataset:second")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API keeps only the other instance" "1" "$(history "$TENANT_HISTORY" "$id" occupancy)"

    id="urn:ngsi-ld:ParkingSpot:delete-all-$RUN"
    ld "$TENANT_HISTORY" POST /entities "{\"id\":\"$id\",\"type\":\"ParkingSpot\",\"occupancy\":[{\"type\":\"Property\",\"value\":1,\"observedAt\":\"2026-01-01T01:00:00Z\"},{\"type\":\"Property\",\"value\":7,\"datasetId\":\"urn:ngsi-ld:Dataset:second\",\"observedAt\":\"2026-01-01T02:00:00Z\"}],\"floor\":{\"type\":\"Property\",\"value\":\"B1\"}}" >/dev/null
    check "history of both instances before deleteAll" "1,7" "$(wait_history "$TENANT_HISTORY" "$id" occupancy "1,7")"
    check "delete all instances of the attribute" 204 "$(ld "$TENANT_HISTORY" DELETE "/entities/$id/attrs/occupancy?deleteAll=true")"
    flushed "$TENANT_HISTORY"
    check "the Temporal API shows no instance after deleteAll" "" "$(history "$TENANT_HISTORY" "$id" occupancy)"
}

dropped_setup() {
    echo "== Dropped tenant schema: data before the drop"
    local id="urn:ngsi-ld:ParkingSpot:dropped-$RUN"
    local tenant
    check "create of the ID in the default tenant" 201 "$(ld "" POST /entities "$(spot "$id" 9 1)")"
    for tenant in "$TENANT_DROP" "$TENANT_DROP_WRITE" "$TENANT_DROP_HISTORY" "$TENANT_HALF"; do
        check "create of the same ID in tenant $tenant" 201 "$(ld "$tenant" POST /entities "$(spot "$id" 1 1)")"
        flushed "$tenant"
    done
    flushed ""
}

dropped() {
    echo "== Dropped tenant schema: the running broker uses a new, empty schema"
    local id="urn:ngsi-ld:ParkingSpot:dropped-$RUN" new="urn:ngsi-ld:ParkingSpot:dropped-new-$RUN" schema got
    # The schemas disappear, the tenants stay in the table "tenant" (an unexpected loss, not the drop procedure).
    check "drop the schemas of two tenants" "" \
        "$(sql -c "DROP SCHEMA $(schema_of "$TENANT_DROP") CASCADE; DROP SCHEMA $(schema_of "$TENANT_DROP_WRITE") CASCADE" 2>&1)"
    check "the tenant no longer has the entity" 404 "$(ld "$TENANT_DROP" GET "/entities/$id")"
    check "a query of the tenant finds no entity" "200 0" \
        "$(code=$(ld "$TENANT_DROP" GET "/entities?type=ParkingSpot"); echo "$code $(jq -r length /tmp/body)")"
    check "the tenant has no history of the entity" 404 "$(ld "$TENANT_DROP" GET "/temporal/entities/$id")"
    check "create the same ID again in the tenant" 201 "$(ld "$TENANT_DROP" POST /entities "$(spot "$id" 2 2)")"
    check "create a new entity in the tenant" 201 "$(ld "$TENANT_DROP" POST /entities "$(spot "$new" 3 3)")"
    check "the tenant reads its new value" "200 2" "$(current "$TENANT_DROP" "$id")"
    check "the default tenant keeps its value" "200 9" "$(current "" "$id")"
    check "the default tenant does not have the new entity" 404 "$(ld "" GET "/entities/$new")"
    flushed "$TENANT_DROP"
    check "the history of the tenant holds only the new value" "2" "$(history "$TENANT_DROP" "$id" occupancy)"
    check "the history of the default tenant holds only its value" "9" "$(history "" "$id" occupancy)"

    echo "== Dropped tenant schema: a batch write is the first use after the drop"
    # In the default tenant the entity exists, so a batch create there would not answer 201.
    check "batch create of the same ID in the tenant" 201 \
        "$(ld "$TENANT_DROP_WRITE" POST /entityOperations/create "[$(spot "$id" 4 4)]")"
    check "the tenant reads its new value" "200 4" "$(current "$TENANT_DROP_WRITE" "$id")"
    check "the default tenant keeps its value" "200 9" "$(current "" "$id")"
    flushed "$TENANT_DROP_WRITE"
    check "the history of the tenant holds only the new value" "4" "$(history "$TENANT_DROP_WRITE" "$id" occupancy)"
    check "the broker creates both schemas again" 2 "$(schema_count "$TENANT_DROP" "$TENANT_DROP_WRITE")"

    echo "== Dropped tenant schema: the history write is the first use after the drop"
    # The drop procedure right after an update, while the update waits in the history buffer (at least 1 s): without
    # the row in "tenant", no scheduled task of the broker uses the tenant, so the history write is the first use.
    schema=$(schema_of "$TENANT_DROP_HISTORY")
    check "update in the tenant" 204 "$(ld "$TENANT_DROP_HISTORY" PATCH "/entities/$id/attrs" "$(occupancy 5 5)")"
    check "drop the schema while the update waits in the history buffer" "" \
        "$(sql -c "BEGIN; DELETE FROM tenant WHERE tenant_id = '$TENANT_DROP_HISTORY'; DROP SCHEMA $schema CASCADE; COMMIT" 2>&1)"
    for _ in $(seq 1 20); do
        got=$(schema_count "$TENANT_DROP_HISTORY")
        [ "$got" = 1 ] && break
        sleep 1
    done
    check "the history write creates the schema again, without a request in the tenant" 1 "$got"
    check "the history of the default tenant holds only its value" "9" "$(history "" "$id" occupancy)"

    echo "== Tenant schema without its last migration: the broker does not use it"
    # As a schema that another use of the tenant creates again and is still migrating: the history of the migrations
    # without its last entry, no tables.
    schema=$(schema_of "$TENANT_HALF")
    check "replace the schema with a schema that is not migrated to the end" "" "$(sql 2>&1 <<SQL
BEGIN;
DELETE FROM tenant WHERE tenant_id = '$TENANT_HALF';
DROP SCHEMA $schema CASCADE;
CREATE SCHEMA $schema AUTHORIZATION scorpio;
CREATE TABLE $schema.flyway_schema_history AS SELECT * FROM public.flyway_schema_history
    WHERE version IS DISTINCT FROM (SELECT max(version) FROM public.flyway_schema_history WHERE success);
ALTER TABLE $schema.flyway_schema_history OWNER TO scorpio;
COMMIT;
SQL
)"
    check "the tenant does not read the entity of the default tenant" 500 "$(ld "$TENANT_HALF" GET "/entities/$id")"
    check "the default tenant keeps its value" "200 9" "$(current "" "$id")"
    check "remove the schema, so that the restart does not migrate it" "" "$(sql -c "DROP SCHEMA $schema CASCADE" 2>&1)"
}

dropped_after_restart() {
    echo "== Dropped tenant schema: after the restart"
    check "the tenant keeps the value written after the drop" "200 2" \
        "$(current "$TENANT_DROP" "urn:ngsi-ld:ParkingSpot:dropped-$RUN")"
}

wait_ready
case "$PHASE" in
    before)
        stubs
        wait_history_live
        isolation
        joins
        subscription
        paging
        history_early_updates
        history_delete
        history_failed_write
        history_missing_entity
        history_write_kinds
        history_attribute_delete
        dropped_setup
        ;;
    dropped)
        dropped
        ;;
    after)
        subscription_after_restart
        dropped_after_restart
        ;;
    *)
        echo "unknown phase $PHASE"
        exit 2
        ;;
esac
echo "$FAILURES failure(s) in phase $PHASE"
[ "$FAILURES" -eq 0 ]
