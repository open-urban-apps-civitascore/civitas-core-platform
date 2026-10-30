# Tests for providers/frost_server.rego - FROST Server Provider

package civitas.authz.providers.frost_server_test

import rego.v1

import data.civitas.authz.providers.frost_server

# =============================================================================
# TEST HELPERS
# =============================================================================

# Legacy helper (no host) — retained only for tests that assert missing-host behaviour.
frost_request(method, path) := {"request": {
	"method": method,
	"path": path,
	"headers": {},
}}

# Canonical helper for published-data requests reaching FROST through APISIX.
# All real-world requests carry a Host header set by APISIX; the provider must enforce it.
frost_request_host(method, path, host) := {"request": {
	"method": method,
	"path": path,
	"headers": {"host": host},
}}

api_host := "api.example.test"

# =============================================================================
# ENDPOINT CONFIGURATION TESTS
# =============================================================================

test_endpoints_loaded if {
	count(frost_server.endpoints) == 16
}

# =============================================================================
# PATH PATTERN MATCHING TESTS (issue #1368 — host- and /v1-isolated)
# =============================================================================

# Base dataset path should match on the configured API host
test_path_pattern_dataset_root if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

test_path_pattern_dataset_uuid if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/550e8400-e29b-41d4-a716-446655440000", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

# STA sub-resource paths should also match (prefix matching)
test_path_pattern_sta_things if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123/Things", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

test_path_pattern_sta_datastreams if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123/Datastreams", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

test_path_pattern_sta_deep_path if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123/Things(1)/Datastreams", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

# Unknown top-level paths return empty (fail-secure)
test_path_pattern_unknown_prefix if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/other/abc-123", api_host)
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Single segment should not match (even on the api host)
test_path_pattern_no_id if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets", api_host)
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Legacy /datasets path (without /v1 prefix) must be rejected — this is the original bug.
test_path_pattern_legacy_shape_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/datasets/abc-123", api_host)
		with data.backends.frost_server.api_host as api_host
	result == ""
}

test_path_pattern_legacy_shape_with_subresource_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/datasets/abc-123/Things", api_host)
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Requests on the wrong virtual host must not match the FROST provider.
test_path_pattern_wrong_host_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "other.example.test")
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Requests without a Host header must be rejected (sanity check).
test_path_pattern_missing_host_rejected if {
	result := frost_server.path_pattern with input as frost_request("GET", "/v1/datasets/abc-123")
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Host matching must be case-insensitive.
test_path_pattern_case_insensitive_host if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "Api.Example.Test")
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

# Host matching must ignore the port (APISIX does the same).
test_path_pattern_host_with_port_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "api.example.test:9080")
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

test_path_pattern_host_with_port_and_mixed_case_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "Api.Example.Test:443")
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}

# The CONFIGURED api_host must be normalised the same way as the request host
# (MR !547 finding 7): an operator configuring `api_host` WITH a port must not
# cause a fail-closed total outage — both sides strip the port before comparing.
test_path_pattern_configured_api_host_with_port_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "api.example.test")
		with data.backends.frost_server.api_host as "api.example.test:9080"
	result == "/v1/datasets/{id}"
}

test_path_pattern_configured_api_host_with_port_and_mixed_case_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "api.example.test:443")
		with data.backends.frost_server.api_host as "Api.Example.Test:9080"
	result == "/v1/datasets/{id}"
}

# A configured IPv6 api_host with port must normalise like the request side.
test_path_pattern_configured_ipv6_api_host_with_port_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "[::1]")
		with data.backends.frost_server.api_host as "[::1]:9080"
	result == "/v1/datasets/{id}"
}

# Port-stripping must not let a WRONG configured host match (sanity check).
test_path_pattern_configured_api_host_with_port_wrong_host_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "api.example.test")
		with data.backends.frost_server.api_host as "other.example.test:9080"
	result == ""
}

# Bracketed IPv6 literals with a port must be parsed correctly (review F3).
test_path_pattern_ipv6_literal_with_port_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "[::1]:9080")
		with data.backends.frost_server.api_host as "[::1]"
	result == "/v1/datasets/{id}"
}

# Bracketed IPv6 literals without a port must also be accepted.
test_path_pattern_ipv6_literal_without_port_accepted if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "[2001:db8::1]")
		with data.backends.frost_server.api_host as "[2001:db8::1]"
	result == "/v1/datasets/{id}"
}

# IPv6 address on the wrong host must still be rejected (sanity check).
test_path_pattern_ipv6_literal_wrong_host_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "[::1]:9080")
		with data.backends.frost_server.api_host as "[fe80::1]"
	result == ""
}

# When no api_host is configured, everything must fail-closed.
test_path_pattern_unconfigured_api_host_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", api_host)
		with data.backends.frost_server.api_host as ""
	result == ""
}

# =============================================================================
# API HOST RESOLUTION TESTS (API_HOST env override)
# =============================================================================

# The API_HOST environment variable is the canonical override and MUST
# take precedence over the (dev-only) backend data `api_host` value.
test_api_host_from_env_takes_precedence if {
	result := frost_server.api_host with opa.runtime as {"env": {"API_HOST": "api.env.test"}}
		with data.backends.frost_server.api_host as "api.data.test"
	result == "api.env.test"
}

# A request on the env-configured host must match, even when the data value differs.
test_path_pattern_matches_env_host if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/abc-123", "api.env.test")
		with opa.runtime as {"env": {"API_HOST": "api.env.test"}}
		with data.backends.frost_server.api_host as "api.data.test"
	result == "/v1/datasets/{id}"
}

# The env host is normalised (case-insensitive, port-stripped) like everything else.
test_api_host_from_env_normalised if {
	result := frost_server.api_host with opa.runtime as {"env": {"API_HOST": "Api.Env.Test:9080"}}
		with data.backends.frost_server.api_host as ""
	result == "api.env.test"
}

# When API_HOST is empty, fall back to the backend data value.
test_api_host_falls_back_to_data_when_env_empty if {
	result := frost_server.api_host with opa.runtime as {"env": {"API_HOST": ""}}
		with data.backends.frost_server.api_host as "api.data.test"
	result == "api.data.test"
}

# When neither env nor data is set, api_host is empty (fail-closed).
test_api_host_empty_when_unconfigured if {
	result := frost_server.api_host with opa.runtime as {"env": {}}
		with data.backends.frost_server.api_host as ""
	result == ""
}

# =============================================================================
# SCOPE ENFORCEMENT TESTS
# =============================================================================

# Resource ID is the dataset ID (third path segment now: /v1/datasets/{id})
test_resource_id if {
	result := frost_server.resource_id with input as frost_request_host("GET", "/v1/datasets/dataset-42", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "dataset-42"
}

test_resource_id_uuid if {
	result := frost_server.resource_id with input as frost_request_host("GET", "/v1/datasets/550e8400-e29b-41d4-a716-446655440000", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "550e8400-e29b-41d4-a716-446655440000"
}

# Resource ID consistent for sub-paths
test_resource_id_with_subpath if {
	result := frost_server.resource_id with input as frost_request_host("GET", "/v1/datasets/dataset-42/Things", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "dataset-42"
}

# Scope type is always DATASET
test_expected_scope_type if {
	result := frost_server.expected_scope_type with input as frost_request_host("GET", "/v1/datasets/dataset-42", api_host)
		with data.backends.frost_server.api_host as api_host
	result == "DATASET"
}

# Always a resource endpoint
test_is_resource_endpoint if {
	frost_server.is_resource_endpoint with input as frost_request_host("GET", "/v1/datasets/dataset-42", api_host)
		with data.backends.frost_server.api_host as api_host
}

# Never a collection endpoint
test_not_collection_endpoint if {
	not frost_server.is_collection_endpoint with input as frost_request_host("GET", "/v1/datasets/dataset-42", api_host)
		with data.backends.frost_server.api_host as api_host
}

# =============================================================================
# PATH VALIDATION SECURITY TESTS
# =============================================================================

test_path_traversal_rejected if {
	result := frost_server.path_pattern with input as frost_request_host("GET", "/v1/datasets/../admin", api_host)
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# resource_id must be undefined (not just path_pattern empty) when the request hits a
# non-API host — scope enforcement reads resource_id, so a leaked value here would scope
# a request that should never have matched. Fail-closed.
test_resource_id_wrong_host_undefined if {
	not frost_server.resource_id with input as frost_request_host("GET", "/v1/datasets/dataset-42", "other.example.test")
		with data.backends.frost_server.api_host as api_host
}

# A reserved third segment (e.g. "me") is not a dataset ID — resource_id must be undefined so
# the request cannot be scoped to a fictitious dataset named after the reserved word.
test_resource_id_reserved_segment_undefined if {
	not frost_server.resource_id with input as frost_request_host("GET", "/v1/datasets/me", api_host)
		with data.backends.frost_server.api_host as api_host
}

# =============================================================================
# NGSI-LD NAMED API PATTERNS (route label civitas-named-api-standard=NGSI_LD)
# =============================================================================

ngsi_ld_request(method, path) := {
	"request": {
		"method": method,
		"path": path,
		"headers": {"host": api_host},
	},
	"route": {"labels": {
		"civitas-named-api-standard": "NGSI_LD",
		"civitas-ngsild-writes-enabled": "true",
		"civitas-ngsild-subscriptions-enabled": "true",
	}},
}

ngsi_ld_base := "/v1/datasets/dataset-42/weather/ngsi-ld/v1"

# Every <rest> of the contract table selects its pattern.
ngsi_ld_expected_patterns := {
	"entities": "/v1/datasets/{id}/ngsi-ld/entities",
	"entities/urn:ngsi-ld:WeatherObserved:1": "/v1/datasets/{id}/ngsi-ld/entity",
	"types": "/v1/datasets/{id}/ngsi-ld/types",
	"types/WeatherObserved": "/v1/datasets/{id}/ngsi-ld/types",
	"attributes": "/v1/datasets/{id}/ngsi-ld/types",
	"attributes/temperature": "/v1/datasets/{id}/ngsi-ld/types",
	"entities/urn:ngsi-ld:WeatherObserved:1/attrs": "/v1/datasets/{id}/ngsi-ld/attrs",
	"entities/urn:ngsi-ld:WeatherObserved:1/attrs/temperature": "/v1/datasets/{id}/ngsi-ld/attr",
	"entityOperations/query": "/v1/datasets/{id}/ngsi-ld/query",
	"entityOperations/create": "/v1/datasets/{id}/ngsi-ld/create",
	"entityOperations/upsert": "/v1/datasets/{id}/ngsi-ld/upsert",
	"entityOperations/update": "/v1/datasets/{id}/ngsi-ld/update",
	"entityOperations/merge": "/v1/datasets/{id}/ngsi-ld/update",
	"entityOperations/delete": "/v1/datasets/{id}/ngsi-ld/delete",
	"subscriptions": "/v1/datasets/{id}/ngsi-ld/subscriptions",
	"subscriptions/urn:ngsi-ld:Subscription:1": "/v1/datasets/{id}/ngsi-ld/subscription",
	"temporal/entities": "/v1/datasets/{id}/ngsi-ld/temporal",
	"temporal/entities/urn:ngsi-ld:WeatherObserved:1": "/v1/datasets/{id}/ngsi-ld/temporal",
	"temporal/entityOperations/query": "/v1/datasets/{id}/ngsi-ld/temporal-query",
	"jsonldContexts/urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0:ParkingSpot": "/v1/datasets/{id}/ngsi-ld/jsonld-context",
}

test_ngsi_ld_patterns if {
	every rest, expected in ngsi_ld_expected_patterns {
		result := frost_server.path_pattern with input as ngsi_ld_request("GET", concat("/", [ngsi_ld_base, rest]))
			with data.backends.frost_server.api_host as api_host
		result == expected
	}
}

# Every pattern the provider derives has an entry in the data file.
test_ngsi_ld_patterns_are_configured if {
	every pattern in {p | some p in ngsi_ld_expected_patterns} {
		frost_server.endpoints[pattern]
	}
}

# The switches of the named API as route labels: a request that a switch turns off gets no pattern.
ngsi_ld_request_with(method, rest, labels) := object.union(
	ngsi_ld_request(method, concat("/", [ngsi_ld_base, rest])),
	{"route": {"labels": labels}},
)

ngsi_ld_pattern_with(method, rest, labels) := p if {
	p := frost_server.path_pattern with input as ngsi_ld_request_with(method, rest, labels)
		with data.backends.frost_server.api_host as api_host
}

ngsi_ld_writes := [
	["POST", "entities"], ["PATCH", "entities/urn:ngsi-ld:WeatherObserved:1"],
	["PUT", "entities/urn:ngsi-ld:WeatherObserved:1"], ["DELETE", "entities/urn:ngsi-ld:WeatherObserved:1"],
	["POST", "entities/urn:ngsi-ld:WeatherObserved:1/attrs"], ["PATCH", "entities/urn:ngsi-ld:WeatherObserved:1/attrs"],
	["PATCH", "entities/urn:ngsi-ld:WeatherObserved:1/attrs/temperature"],
	["PUT", "entities/urn:ngsi-ld:WeatherObserved:1/attrs/temperature"],
	["DELETE", "entities/urn:ngsi-ld:WeatherObserved:1/attrs/temperature"],
	["POST", "entityOperations/create"], ["POST", "entityOperations/upsert"],
	["POST", "entityOperations/update"], ["POST", "entityOperations/merge"], ["POST", "entityOperations/delete"],
]

ngsi_ld_reads := [
	["GET", "entities"], ["GET", "entities/urn:ngsi-ld:WeatherObserved:1"], ["GET", "types"],
	["POST", "entityOperations/query"], ["GET", "temporal/entities"], ["POST", "temporal/entityOperations/query"],
]

test_ngsi_ld_writes_switch_off_has_no_pattern if {
	every labels in [
		{"civitas-ngsild-writes-enabled": "false"},
		{"civitas-ngsild-writes-enabled": "yes"},
		{"civitas-ngsild-writes-enabled": null},
	] {
		every w in ngsi_ld_writes {
			ngsi_ld_pattern_with(w[0], w[1], labels) == ""
		}
	}
}

test_ngsi_ld_writes_switch_on_has_pattern if {
	every w in ngsi_ld_writes {
		ngsi_ld_pattern_with(w[0], w[1], {}) != ""
	}
}

test_ngsi_ld_writes_switch_off_keeps_reads if {
	every r in ngsi_ld_reads {
		ngsi_ld_pattern_with(r[0], r[1], {"civitas-ngsild-writes-enabled": "false"}) != ""
	}
}

test_ngsi_ld_subscriptions_switch_off if {
	off := {"civitas-ngsild-subscriptions-enabled": "false"}
	ngsi_ld_pattern_with("POST", "subscriptions", off) == ""
	ngsi_ld_pattern_with("PATCH", "subscriptions/urn:ngsi-ld:Subscription:u:1", off) == ""
	ngsi_ld_pattern_with("GET", "subscriptions", off) != ""
	ngsi_ld_pattern_with("GET", "subscriptions/urn:ngsi-ld:Subscription:u:1", off) != ""
	ngsi_ld_pattern_with("DELETE", "subscriptions/urn:ngsi-ld:Subscription:u:1", off) != ""
	ngsi_ld_pattern_with("POST", "entities", off) != ""
}

# A route without the switch labels has writes and subscription changes off.
test_ngsi_ld_missing_switch_labels_are_off if {
	i := {
		"request": {"method": "POST", "path": concat("/", [ngsi_ld_base, "entities"]), "headers": {"host": api_host}},
		"route": {"labels": {"civitas-named-api-standard": "NGSI_LD"}},
	}
	p1 := frost_server.path_pattern with input as i with data.backends.frost_server.api_host as api_host
	p1 == ""
	i2 := json.patch(i, [{"op": "replace", "path": "/request/path", "value": concat("/", [ngsi_ld_base, "subscriptions"])}])
	p2 := frost_server.path_pattern with input as i2 with data.backends.frost_server.api_host as api_host
	p2 == ""
}

# Anything else under an NGSI_LD route gets no pattern and is therefore denied.
test_ngsi_ld_unknown_rest_has_no_pattern if {
	every rest in {
		"csourceRegistrations",
		"jsonldContexts",
		"jsonldContexts/x/y",
		"entityOperations/purge",
		"entityOperations",
		"entities/x/attrs/a/b",
		"entities/x/other",
		"subscriptions/x/y",
		"temporal",
		"temporal/entities/x/attrs",
		"temporal/other",
		"temporal/entityOperations/purge",
		"subscription-management",
		"subscription-management/x",
		"entities/",
	} {
		result := frost_server.path_pattern with input as ngsi_ld_request("GET", concat("/", [ngsi_ld_base, rest]))
			with data.backends.frost_server.api_host as api_host
		result == ""
	}
}

# The dataset root and the slug root of an NGSI_LD route are not part of the NGSI-LD API.
test_ngsi_ld_route_outside_api_has_no_pattern if {
	every path in {
		"/v1/datasets/dataset-42",
		"/v1/datasets/dataset-42/weather",
		"/v1/datasets/dataset-42/weather/ngsi-ld",
		"/v1/datasets/dataset-42/weather/ngsi-ld/v1",
		"/v1/datasets/dataset-42/weather/other/v1/entities",
		"/v1/datasets/dataset-42/weather/ngsi-ld/v2/entities",
	} {
		result := frost_server.path_pattern with input as ngsi_ld_request("GET", path)
			with data.backends.frost_server.api_host as api_host
		result == ""
	}
}

# The NGSI-LD patterns stay scoped to the dataset of the path.
test_ngsi_ld_resource_id if {
	result := frost_server.resource_id with input as ngsi_ld_request("GET", concat("/", [ngsi_ld_base, "entities"]))
		with data.backends.frost_server.api_host as api_host
	result == "dataset-42"
}

# The host guard applies to NGSI_LD routes too.
test_ngsi_ld_wrong_host_has_no_pattern if {
	request := json.patch(ngsi_ld_request("GET", concat("/", [ngsi_ld_base, "entities"])), [{"op": "replace", "path": "/request/headers/host", "value": "other.example.test"}])
	result := frost_server.path_pattern with input as request
		with data.backends.frost_server.api_host as api_host
	result == ""
}

# Without the route label an NGSI-LD-shaped path keeps today's behaviour.
test_ngsi_ld_path_without_label_keeps_dataset_pattern if {
	result := frost_server.path_pattern with input as frost_request_host("GET", concat("/", [ngsi_ld_base, "entities"]), api_host)
		with data.backends.frost_server.api_host as api_host
	result == "/v1/datasets/{id}"
}
