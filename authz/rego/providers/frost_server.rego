# CIVITAS CORE AuthZ - FROST Server Provider
# Maps HTTP requests for the FROST Server (OGC SensorThings API proxy).
#
# FROST is accessed via APISIX gateway on the public API virtual host (issue #1368):
#
#   https://api.<domain>/v1/datasets/{dataset_id}       →  DATASET_PAYLOAD_READ (STA service root)
#   https://api.<domain>/v1/datasets/{dataset_id}/...   →  DATASET_PAYLOAD_READ (STA sub-resources)
#
# The {dataset_id} is the same dataset ID from portal_backend's PostgreSQL.
# APISIX proxy-rewrite maps /v1/datasets/{id}/* to the upstream FROST path.
# OPA checks that the user has DATASET_PAYLOAD_READ for that specific dataset — reading SensorThings
# *content* requires payload access, not the broader metadata-level DATASET_READ. (The /apis
# discovery endpoint is served by portal_backend and is gated separately.)
#
# Secondary sanity check: the provider enforces that the request arrived via the
# configured API gateway host (data.backends.frost_server.api_host). This catches
# unexpected paths (service-to-service calls, sidecar misconfigurations, lost
# `hosts` filters) and fails closed, preventing a stray `Host` header from
# silently slipping through.

package civitas.authz.providers.frost_server

import rego.v1

import data.civitas.authz.lib.restmapper

# =============================================================================
# ENDPOINT CONFIGURATION
# =============================================================================

# Endpoints map from data file
endpoints := data.backends.frost_server.endpoints if {
	data.backends.frost_server.endpoints
}

endpoints := {} if {
	not data.backends.frost_server.endpoints
}

# =============================================================================
# HOST MATCHING (sanity check for issue #1368)
# =============================================================================

# Shared normalisation for host comparison: lowercase, port stripped. APISIX does
# host matching on the name only (ignoring the port), so BOTH sides — the incoming
# Host header and the configured api_host — are normalised identically. Otherwise a
# port on either side (client sends `api.example.test:9080`, or an operator
# configures `api_host: api.example.test:9080`) would make the comparison fail and
# deny ALL FROST payload requests (fail-closed total outage).
#
# Handles two cases:
#   - IPv6 bracketed literals: `[::1]:9080` → `[::1]`
#     (cannot split on `:` because colons appear inside the address)
#   - Everything else: split on `:` and take the first component.
host_without_port(raw) := lower(substring(raw, 0, indexof(raw, "]") + 1)) if {
	startswith(raw, "[")
	indexof(raw, "]") > 0
}

host_without_port(raw) := lower(split(raw, ":")[0]) if {
	not startswith(raw, "[")
}

# Configured API host, resolved from (priority order):
#   1. API_HOST env var (opa.runtime().env) — production source. This is the
#      platform-wide public API host, shared by FROST, GeoServer and any other
#      backend served on the same gateway virtual host.
#   2. data.backends.frost_server.api_host — test-only fallback (not shipped in
#      the bundle; injected via `with data...` in tests).
# Empty when neither is set → fail closed.

default raw_api_host := ""

raw_api_host := host if {
	host := opa.runtime().env.API_HOST
	host != ""
}

raw_api_host := data.backends.frost_server.api_host if {
	not env_api_host_set
	data.backends.frost_server.api_host
}

# True when API_HOST is present and non-empty in the runtime environment.
env_api_host_set if {
	host := opa.runtime().env.API_HOST
	host != ""
}

# Configured API host (normalised). Empty if unconfigured → fail-closed.
default api_host := ""

api_host := host_without_port(raw_api_host) if {
	raw_api_host != ""
}

# Incoming request's Host header (normalised, empty if missing).
default request_host := ""

request_host := host_without_port(input.request.headers.host) if {
	input.request.headers.host
}

# True when the request targets the configured API host.
is_api_host if {
	api_host != ""
	request_host == api_host
}

# =============================================================================
# PATH VALIDATION
# =============================================================================
# Shared validation for the FROST published-data URI shape. Both `path_pattern`
# and `resource_id` build on this, so there is a single source of truth for the
# expected host + prefix + dataset-id layout (DRY, see review feedback).

# Parsed segments of the incoming request path, cached once for reuse below.
path_parts := restmapper.parse_path(input.request.path)

# Segments of a valid FROST published-data request: `["v1", "datasets", "<id>", ...]`
# Undefined when the request does not match — downstream rules using this helper
# inherit fail-closed semantics for free.
v1_dataset_parts := path_parts if {
	is_api_host
	count(path_parts) >= 3
	path_parts[0] == "v1"
	path_parts[1] == "datasets"
	path_parts[2] != ""
	not restmapper.is_reserved_segment(path_parts[2])
}

# =============================================================================
# PATH PATTERN MATCHING
# =============================================================================

default path_pattern := ""

# Match any request path starting with /v1/datasets/{uuid}[/*] ON THE API HOST.
# All FROST sub-resources (Things, Datastreams, Observations, etc.) map to the
# same /v1/datasets/{id} pattern — permission is always DATASET_PAYLOAD_READ (content access).
#
# Uses prefix matching instead of genericrestmapper because FROST paths have
# the dataset ID at position 2 (not at the generic REST position).
path_pattern := "/v1/datasets/{id}" if {
	v1_dataset_parts
	not is_ngsi_ld_route
}

# =============================================================================
# NGSI-LD NAMED APIS
# =============================================================================
# An NGSI_LD named API route (APISIX route label `civitas-named-api-standard: NGSI_LD`)
# carries the NGSI-LD API below `/v1/datasets/{id}/{slug}/ngsi-ld/v1/<rest>`. Reads, writes,
# subscriptions and the temporal API need different permissions, so `<rest>` selects one
# of the `/v1/datasets/{id}/ngsi-ld/...` patterns of the data file. A `<rest>` that no rule
# below names gets no pattern and is denied (fail-closed). Other routes keep the single
# `/v1/datasets/{id}` pattern above.

is_ngsi_ld_route if {
	input.route.labels["civitas-named-api-standard"] == "NGSI_LD"
}

# The segments after `/v1/datasets/{id}/{slug}/ngsi-ld/v1/`. Undefined when the request
# does not have that shape or has an empty segment.
ngsi_ld_parts := parts if {
	is_ngsi_ld_route
	count(v1_dataset_parts) >= 7
	v1_dataset_parts[3] != ""
	v1_dataset_parts[4] == "ngsi-ld"
	v1_dataset_parts[5] == "v1"
	parts := array.slice(v1_dataset_parts, 6, count(v1_dataset_parts))
	every segment in parts {
		segment != ""
	}
}

path_pattern := concat("/", ["/v1/datasets/{id}/ngsi-ld", ngsi_ld_endpoint]) if {
	ngsi_ld_endpoint
	not ngsi_ld_switched_off
}

# The switches "Enable data writes" and "Enable subscriptions" of the named API, as route labels
# with the value "true" or "false". A missing label is off. A request that a switch turns off gets
# no pattern and is denied. Reads stay; so do reading and deleting a subscription.
ngsi_ld_switch_on(label) if input.route.labels[label] == "true"

# Writes of entities and attributes: everything but GET on the entity endpoints, and the batch
# operations except query.
ngsi_ld_write_endpoints := {"entities", "entity", "attrs", "attr", "create", "upsert", "update", "delete"}

ngsi_ld_switched_off if {
	ngsi_ld_endpoint in ngsi_ld_write_endpoints
	input.request.method != "GET"
	not ngsi_ld_switch_on("civitas-ngsild-writes-enabled")
}

# Create and change a subscription.
ngsi_ld_switched_off if {
	ngsi_ld_endpoint == "subscriptions"
	input.request.method == "POST"
	not ngsi_ld_switch_on("civitas-ngsild-subscriptions-enabled")
}

ngsi_ld_switched_off if {
	ngsi_ld_endpoint == "subscription"
	input.request.method == "PATCH"
	not ngsi_ld_switch_on("civitas-ngsild-subscriptions-enabled")
}

# The collection and the item of a resource get separate patterns, so that each one allows only
# the methods the standard defines for it (G-11: defence in depth next to the plugin).

# entities (collection)
ngsi_ld_endpoint := "entities" if {
	ngsi_ld_parts == ["entities"]
}

# entities/{id}
ngsi_ld_endpoint := "entity" if {
	ngsi_ld_parts[0] == "entities"
	count(ngsi_ld_parts) == 2
}

# types, types/{type}, attributes, attributes/{attr}
ngsi_ld_endpoint := "types" if {
	ngsi_ld_parts[0] in {"types", "attributes"}
	count(ngsi_ld_parts) <= 2
}

# entities/{id}/attrs
ngsi_ld_endpoint := "attrs" if {
	ngsi_ld_parts[0] == "entities"
	ngsi_ld_parts[2] == "attrs"
	count(ngsi_ld_parts) == 3
}

# entities/{id}/attrs/{attr}
ngsi_ld_endpoint := "attr" if {
	ngsi_ld_parts[0] == "entities"
	ngsi_ld_parts[2] == "attrs"
	count(ngsi_ld_parts) == 4
}

# entityOperations/{operation}
ngsi_ld_endpoint := ngsi_ld_batch_operations[ngsi_ld_parts[1]] if {
	ngsi_ld_parts[0] == "entityOperations"
	count(ngsi_ld_parts) == 2
}

ngsi_ld_batch_operations := {
	"query": "query",
	"create": "create",
	"upsert": "upsert",
	"update": "update",
	"merge": "update",
	"delete": "delete",
}

# subscriptions (collection)
ngsi_ld_endpoint := "subscriptions" if {
	ngsi_ld_parts == ["subscriptions"]
}

# subscriptions/{id}
ngsi_ld_endpoint := "subscription" if {
	ngsi_ld_parts[0] == "subscriptions"
	count(ngsi_ld_parts) == 2
}

# temporal/entities, temporal/entities/{id}
ngsi_ld_endpoint := "temporal" if {
	ngsi_ld_parts[0] == "temporal"
	ngsi_ld_parts[1] == "entities"
	count(ngsi_ld_parts) <= 3
}

# jsonldContexts/{id}: the @context of an entity type of the Dataset, ID <URN>:<type> (D1, D8). The
# collection and every other jsonldContexts path stay without a pattern and are denied.
ngsi_ld_endpoint := "jsonld-context" if {
	ngsi_ld_parts[0] == "jsonldContexts"
	count(ngsi_ld_parts) == 2
}

# temporal/entityOperations/query: a read through POST, like entityOperations/query.
ngsi_ld_endpoint := "temporal-query" if {
	ngsi_ld_parts == ["temporal", "entityOperations", "query"]
}

# =============================================================================
# SCOPE ENFORCEMENT
# =============================================================================
# FROST paths are /v1/datasets/{dataset_id}[/*] — the {id} is always a dataset ID.
# Scope type is always DATASET since all FROST access is dataset-scoped.

# Extract dataset ID from path (third segment: /v1/datasets/{id}[/*]).
resource_id := v1_dataset_parts[2]

# All FROST endpoints are dataset-scoped
expected_scope_type := "DATASET" if {
	path_pattern != ""
}

# FROST endpoints are always resource endpoints (dataset-specific)
is_resource_endpoint if {
	resource_id
}

# Collection endpoint if marked in data (currently none — FROST is always dataset-scoped).
is_collection_endpoint if {
	restmapper.is_collection_pattern(path_pattern, endpoints)
}
