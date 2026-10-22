# Tests for ngsild.rego: the decisions of the NGSI-LD guard (spec epic-295, D10, contract C11).
# Every rule has an allowed and a blocked case.

package civitas.ngsild_test

import rego.v1

import data.civitas.ngsild
import data.test.helpers.mock_http

ds := "3f6c2a1e-0000-4000-8000-000000000001"

other_ds := "9a8b7c6d-0000-4000-8000-000000000002"

owner := "5b0f3c1e-1111-4222-8333-444455556666"

internal_base := "http://portal-backend:8080/v1/contexts"

public_base := concat("", ["http://api.localhost:9080/v1/datasets/", ds])

core_context := "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld"

spot_context := concat("", [internal_base, "/urn:ds:parking:1.0.0:ParkingSpot"])

site_context := concat("", [internal_base, "/urn:ds:site:1.0.0:ParkingSite"])

config := {
	"dataset_id": ds,
	"core_context": core_context,
	"context_public_base": public_base,
	"context_internal_base": internal_base,
	"entity_types": [
		{
			"type": "ParkingSpot",
			"context_url": spot_context,
			"attributes": {
				"status": "Property", "capacity": "Property", "refParkingSite": "Relationship",
				"location": "GeoProperty", "name": "LanguageProperty",
			},
		},
		{
			"type": "ParkingSite",
			"context_url": site_context,
			"attributes": {"capacity": "Property", "address": "Property"},
		},
	],
	"notification_allowlist": ["https://*.stadt-x.de/"],
	"anonymous_max_lifetime_seconds": 3600,
	"max_join_level": 1,
	"history_enabled": true,
	"subscriptions_enabled": true,
	"writes_enabled": true,
	"resolve_targets": true,
}

eid(local) := concat("", ["urn:ngsi-ld:", ds, ":", local])

foreign_eid(local) := concat("", ["urn:ngsi-ld:", other_ds, ":", local])

sid(sub, local) := concat("", ["urn:ngsi-ld:Subscription:", ds, ":", sub, ":", local])

# =============================================================================
# INPUT BUILDERS AND DECISIONS
# =============================================================================

anonymous_input(m, request) := {
	"request": {"method": m, "path": "/x", "headers": {}},
	"ngsild": {"config": config, "request": object.union({"path_dataset": ds}, request)},
}

user_input(m, request, sub) := object.union(
	anonymous_input(m, request),
	{"request": {"headers": {"X-Userinfo": mock_http.encode_userinfo(sub)}}},
)

with_config(i, changes) := object.union(i, {"ngsild": {"config": changes}})

with_response(i, response) := object.union(i, {"ngsild": {"response": response}})

# The user context: no assignment, DATASET_SUBSCRIPTION_MANAGE on the Dataset, on its Data pool,
# on the Tenant, or on another Dataset.
user_context(assignments) := {
	"userId": "u-1",
	"externalId": owner,
	"groups": [{"id": "g-1", "name": "G", "assignments": assignments}],
}

manage(scope_type, scope_id) := [{
	"roleId": "r-1", "roleName": "DataSteward", "roleType": "DATA",
	"scopeType": scope_type, "scopeId": scope_id,
	"permissions": ["DATASET_PAYLOAD_READ", "DATASET_SUBSCRIPTION_MANAGE"],
}]

read_only := [{
	"roleId": "r-2", "roleName": "Reader", "roleType": "DATA",
	"scopeType": "DATASET", "scopeId": ds,
	"permissions": ["DATASET_PAYLOAD_READ"],
}]

decide(i) := d if {
	d := ngsild.decision with input as i
		with data.config as mock_http.mock_config
		with http.send as mock_send_reader
}

decide_as(i, assignments) := d if {
	d := ngsild.decision with input as i
		with data.config as mock_http.mock_config
		with http.send as mock_send_reader
		with data.fixture_assignments as assignments
}

mock_send_reader(req) := {"status_code": 200, "body": {"poolId": "pool-1", "openDataAccess": false}} if {
	contains(req.url, "dataset-pool")
}

mock_send_reader(req) := {"status_code": 200, "body": user_context(fixture_assignments)} if {
	not contains(req.url, "dataset-pool")
}

default fixture_assignments := []

fixture_assignments := data.fixture_assignments

allowed(d) if d.allow == true

denied(d, status) if {
	d.allow == false
	d.status == status
}

# =============================================================================
# PATH, LINK CONTEXT, JOIN LEVEL
# =============================================================================

test_path_dataset_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "query_entities"})))
}

test_path_dataset_of_another_dataset_denied if {
	d := decide(anonymous_input("GET", {"kind": "query_entities", "path_dataset": other_ds}))
	denied(d, 404)
	d.reason == "dataset in the path does not match the route"
}

test_link_context_of_dataset_allowed if {
	every url in [
		core_context, spot_context,
		concat("", [public_base, "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"]),
	] {
		allowed(decide(anonymous_input("GET", {"kind": "query_entities", "link_context": url})))
	}
}

test_link_context_foreign_denied if {
	every url in [
		"https://evil.example.org/context.jsonld",
		concat("", [public_base, "/Parking-API/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"]),
		concat("", [public_base, "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:other:1.0.0:Other"]),
		concat("", ["http://api.localhost:9080/v1/datasets/", other_ds, "/a/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"]),
		concat("", [internal_base, "/urn:ds:other:1.0.0:Other"]),
	] {
		d := decide(anonymous_input("GET", {"kind": "query_entities", "link_context": url}))
		denied(d, 400)
		d.reason == "the @context link is not a context of this dataset"
	}
}

test_join_level_up_to_maximum_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "query_entities", "join_level": 1})))
}

test_join_level_above_maximum_denied if {
	d := decide(anonymous_input("GET", {"kind": "query_entities", "join_level": 2}))
	denied(d, 400)
	d.reason == "joinLevel must not be above 1"
}

# =============================================================================
# TEMPORAL API (AC-21 to AC-23)
# =============================================================================

test_temporal_read_with_history_on_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "temporal_query"})))
	allowed(decide(anonymous_input("GET", {"kind": "temporal_entity", "path_id": eid("ParkingSpot:1")})))
	allowed(decide(anonymous_input("POST", {"kind": "temporal_query_post"})))
}

test_temporal_with_history_off_denied if {
	every k in ["temporal_query", "temporal_entity", "temporal_query_post"] {
		d := decide(with_config(anonymous_input("GET", {"kind": k}), {"history_enabled": false}))
		denied(d, 503)
	}
}

test_temporal_without_history_key_denied if {
	i := anonymous_input("GET", {"kind": "temporal_query"})
	d := decide(json.remove(i, ["ngsild/config/history_enabled"]))
	denied(d, 503)
}

test_temporal_write_denied if {
	denied(decide(anonymous_input("PATCH", {"kind": "temporal_entity", "path_id": eid("ParkingSpot:1")})), 405)
	denied(decide(anonymous_input("GET", {"kind": "temporal_query_post"})), 405)
}

test_temporal_history_off_before_method if {
	d := decide(with_config(anonymous_input("DELETE", {"kind": "temporal_entity"}), {"history_enabled": false}))
	denied(d, 503)
}

# =============================================================================
# SUBSCRIPTIONS: ACCESS, SWITCH, OWNER (AC-24 to AC-32, AC-55)
# =============================================================================

sub_request(path_id) := {"kind": "subscription", "subscription": {"path_id": path_id}}

test_own_subscription_allowed if {
	allowed(decide(user_input("GET", sub_request(sid(owner, "L1")), owner)))
	allowed(decide(user_input("DELETE", sub_request(sid(owner, "L1")), owner)))
	allowed(decide(user_input("PATCH", sub_request(sid(owner, "L1")), owner)))
}

test_subscription_anonymous_denied if {
	d := decide(anonymous_input("GET", sub_request(sid("anonymous", "L1"))))
	denied(d, 403)
	d.reason == "anonymous clients can only create subscriptions"
}

test_subscription_of_another_client_denied if {
	d := decide_as(user_input("GET", sub_request(sid("someone-else", "L1")), owner), read_only)
	denied(d, 404)
	d.reason == "the subscription belongs to another client"
}

test_subscription_owner_prefix_is_exact if {
	# owner "5b0f…" must not match the IDs of an owner "5b0f…x"
	d := decide_as(user_input("GET", sub_request(sid(concat("", [owner, "x"]), "L1")), owner), read_only)
	denied(d, 404)
}

test_subscription_of_another_dataset_denied if {
	other := concat("", ["urn:ngsi-ld:Subscription:", other_ds, ":", owner, ":L1"])
	d := decide(user_input("GET", sub_request(other), owner))
	denied(d, 404)
	d.reason == "the subscription is not in this dataset"
}

test_subscription_without_id_denied if {
	denied(decide(user_input("GET", {"kind": "subscription"}, owner)), 404)
}

test_manager_sees_subscription_of_another_client if {
	i := user_input("GET", sub_request(sid("someone-else", "L1")), owner)
	allowed(decide_as(i, manage("DATASET", ds)))
	allowed(decide_as(i, manage("DATAPOOL", "pool-1")))
	allowed(decide_as(i, manage("TENANT", "tenant-1")))
	allowed(decide_as(i, manage(null, null)))
}

test_manager_of_another_scope_denied if {
	i := user_input("GET", sub_request(sid("someone-else", "L1")), owner)
	denied(decide_as(i, manage("DATASET", other_ds)), 404)
	denied(decide_as(i, manage("DATAPOOL", "pool-2")), 404)
}

test_list_anonymous_denied if {
	d := decide(anonymous_input("GET", {"kind": "list_subscriptions"}))
	denied(d, 403)
	d.reason == "anonymous clients cannot list subscriptions"
}

test_list_logged_in_allowed if {
	allowed(decide_as(user_input("GET", {"kind": "list_subscriptions"}, owner), read_only))
}

test_switch_off_blocks_create_and_patch if {
	off := {"subscriptions_enabled": false}
	d1 := decide(with_config(anonymous_input("POST", {"kind": "create_subscription"}), off))
	denied(d1, 403)
	d1.reason == "subscriptions are not enabled for this API"
	d2 := decide(with_config(user_input("PATCH", sub_request(sid(owner, "L1")), owner), off))
	denied(d2, 403)
	d2.reason == "subscriptions are not enabled for this API"
}

test_switch_missing_key_is_off if {
	i := anonymous_input("POST", {"kind": "create_subscription"})
	denied(decide(json.remove(i, ["ngsild/config/subscriptions_enabled"])), 403)
}

test_switch_off_allows_read_and_delete if {
	off := {"subscriptions_enabled": false}
	allowed(decide(with_config(user_input("GET", sub_request(sid(owner, "L1")), owner), off)))
	allowed(decide(with_config(user_input("DELETE", sub_request(sid(owner, "L1")), owner), off)))
	allowed(decide_as(with_config(user_input("GET", {"kind": "list_subscriptions"}, owner), off), read_only))
}

new_subscription(id, target, addresses) := {
	"kind": "create_subscription",
	"subscription": {"id": id, "target": target, "addresses": addresses, "now": 1760522400},
}

test_create_own_subscription_allowed if {
	r := new_subscription(sid(owner, "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	allowed(decide(user_input("POST", r, owner)))
}

test_create_with_invalid_user_id_denied if {
	r := new_subscription(sid("a:b", "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	d := decide(user_input("POST", r, "a:b"))
	denied(d, 403)
	d.reason == "the user ID cannot be used in a subscription ID"
	denied(decide(user_input("POST", r, "anonymous")), 403)
}

test_list_with_invalid_user_id if {
	denied(decide_as(user_input("GET", {"kind": "list_subscriptions"}, "a:b"), read_only), 403)
	allowed(decide_as(user_input("GET", {"kind": "list_subscriptions"}, "a:b"), manage("DATASET", ds)))
}

test_create_with_id_of_another_owner_denied if {
	r := new_subscription(sid("someone-else", "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	d := decide(user_input("POST", r, owner))
	denied(d, 400)
	startswith(d.reason, "the subscription ID must have the form")
}

test_create_with_bad_local_id_denied if {
	r := new_subscription(sid(owner, "L/1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	denied(decide(user_input("POST", r, owner)), 400)
}

test_anonymous_create_gets_maximum_lifetime if {
	r := new_subscription(sid("anonymous", "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	d := decide(anonymous_input("POST", r))
	allowed(d)
	d.max_expires_at == 1760522400 + 3600
}

test_logged_in_create_has_no_maximum_lifetime if {
	r := new_subscription(sid(owner, "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	d := decide(user_input("POST", r, owner))
	not d.max_expires_at
}

test_anonymous_create_with_owner_id_denied if {
	r := new_subscription(sid(owner, "L1"), "https://hooks.stadt-x.de/n", ["93.184.216.34"])
	denied(decide(anonymous_input("POST", r)), 400)
}

# =============================================================================
# NOTIFICATION TARGETS (AC-29, AC-30, E2, E5)
# =============================================================================

target_decision(target, addresses) := decide(user_input(
	"POST",
	new_subscription(sid(owner, "L1"), target, addresses),
	owner,
))

test_target_in_allowlist_allowed if {
	allowed(target_decision("https://hooks.stadt-x.de/n", ["93.184.216.34", "2606:2800:220:1:248:1893:25c8:1946"]))
}

test_target_not_in_allowlist_denied if {
	d := target_decision("https://evil.example.org/n", ["93.184.216.34"])
	denied(d, 403)
	d.reason == "notification target is not in the allowlist of the dataset"
}

test_target_forbidden_hosts_denied if {
	every t in [
		"https://localhost/n", "https://10.0.0.1/n", "https://[::1]/n", "https://intern.svc/n",
		"https://hooks/n", "https://0x7f.0.0.1/n", "https://[::ffff:127.0.0.1]/n",
	] {
		denied(target_decision(t, ["93.184.216.34"]), 403)
	}
}

test_target_that_resolves_to_private_address_denied if {
	every a in ["10.1.2.3", "127.0.0.1", "169.254.169.254", "::1", "fd00::1", "::ffff:10.0.0.1", "not-an-ip"] {
		d := target_decision("https://hooks.stadt-x.de/n", ["93.184.216.34", a])
		denied(d, 403)
		d.reason == "notification target: the host name resolves to a private or reserved address"
	}
}

# The resolved addresses of the former plugin tests (E2, G-9): blocked and allowed.
test_resolved_address_ranges if {
	every a in [
		"10.96.0.1", "10.0.0.5", "192.168.1.10", "100.64.1.1", "fd00:0:0:0:0:0:0:1",
		"0:0:0:0:0:ffff:7f00:1", "0:0:0:0:0:0:0:1", "FE80:0:0:0:0:0:0:1", "not-an-ip",
		"::ffff:0:a00:1", "::ffff:0:10.0.0.1", "0:0:0:0:ffff:0:5db8:d70e", "010.0.0.1",
	] {
		ngsild.address_blocked(a)
	}
	every a in [
		"93.184.215.14", "2606:2800:21f:cb07:6820:80da:af6b:8b2c", "2a00:1450:4001:0:0:0:0:200e",
		"0:0:0:1:ffff:0:5db8:d70e",
	] {
		not ngsild.address_blocked(a)
	}
}

test_target_not_resolved_denied if {
	every addresses in [null, []] {
		d := target_decision("https://hooks.stadt-x.de/n", addresses)
		denied(d, 403)
		d.reason == "notification target: the host name cannot be resolved"
	}
}

test_target_without_resolution_when_switched_off if {
	i := user_input("POST", new_subscription(sid(owner, "L1"), "https://hooks.stadt-x.de/n", null), owner)
	allowed(decide(with_config(i, {"resolve_targets": false})))
}

test_target_patch_checked if {
	r := {"kind": "subscription", "subscription": {"path_id": sid(owner, "L1"), "target": "https://evil.example.org/", "addresses": ["93.184.216.34"]}}
	denied(decide(user_input("PATCH", r, owner)), 403)
	r2 := {"kind": "subscription", "subscription": {"path_id": sid(owner, "L1"), "target": "https://a.stadt-x.de/", "addresses": ["93.184.216.34"]}}
	allowed(decide(user_input("PATCH", r2, owner)))
}

# Shared test vectors (t/target-cases.json of the plugin, G-14).
test_shared_vectors_allowlist_entries if {
	wrong := [c.entry |
		some c in data.vectors.target_cases.entries
		entry_valid(c.entry) != c.valid
	]
	count(wrong) == 0
}

test_shared_vectors_targets if {
	wrong := [c.target |
		some c in data.vectors.target_cases.targets
		target_ok(c.target, c.entries) != c.allowed
	]
	count(wrong) == 0
}

entry_valid(e) if {
	ngsild.valid_allowlist_entry(e)
} else := false

target_ok(t, entries) if {
	ngsild.target_allowed(t, entries)
} else := false

# =============================================================================
# "ENABLE DATA WRITES" (AC-50, AC-51)
# =============================================================================

write_requests := [
	["POST", "create_entity"], ["PUT", "replace_entity"], ["PATCH", "merge_entity"],
	["POST", "append_attrs"], ["PATCH", "update_attrs"], ["PATCH", "patch_attr"],
	["PUT", "replace_attr"], ["DELETE", "delete_entity"], ["DELETE", "delete_attr"],
	["POST", "batch"],
]

test_writes_on_allowed if {
	every w in write_requests {
		allowed(decide(user_input(w[0], {"kind": w[1], "path_id": eid("ParkingSpot:1")}, owner)))
	}
}

test_writes_off_denied if {
	every w in write_requests {
		d := decide(with_config(user_input(w[0], {"kind": w[1], "path_id": eid("ParkingSpot:1")}, owner), {"writes_enabled": false}))
		denied(d, 403)
		d.reason == "data writes are not enabled for this API"
	}
}

test_writes_missing_key_is_off if {
	i := user_input("POST", {"kind": "create_entity"}, owner)
	denied(decide(json.remove(i, ["ngsild/config/writes_enabled"])), 403)
}

test_writes_off_allows_reads if {
	off := {"writes_enabled": false}
	every r in [
		["GET", {"kind": "query_entities"}], ["GET", {"kind": "retrieve_entity", "path_id": eid("ParkingSpot:1")}],
		["POST", {"kind": "query_post"}], ["GET", {"kind": "temporal_query"}], ["GET", {"kind": "types"}],
	] {
		allowed(decide(with_config(user_input(r[0], r[1], owner), off)))
	}
}

# =============================================================================
# RESOURCES IN THE PATH
# =============================================================================

test_entity_in_path_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "retrieve_entity", "path_id": eid("ParkingSpot:1")})))
}

test_entity_of_another_dataset_in_path_denied if {
	every id in [foreign_eid("ParkingSpot:1"), concat("", ["urn:ngsi-ld:", ds, ":"]), "x"] {
		d := decide(anonymous_input("GET", {"kind": "retrieve_entity", "path_id": id}))
		denied(d, 404)
		d.reason == "the entity is not in this dataset"
	}
}

test_context_of_dataset_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "serve_context", "context_id": "urn:ds:parking:1.0.0:ParkingSpot"})))
}

test_context_of_another_dataset_denied if {
	every id in ["urn:ds:other:1.0.0:Other", "urn:ds:parking:2.0.0:ParkingSpot"] {
		denied(decide(anonymous_input("GET", {"kind": "serve_context", "context_id": id})), 404)
	}
	denied(decide(anonymous_input("GET", {"kind": "serve_context"})), 404)
}

test_type_and_attribute_names if {
	allowed(decide(anonymous_input("GET", {"kind": "types", "type_name": "ParkingSpot"})))
	allowed(decide(anonymous_input("GET", {"kind": "types"})))
	denied(decide(anonymous_input("GET", {"kind": "types", "type_name": "Weather"})), 404)
	allowed(decide(anonymous_input("GET", {"kind": "attributes", "attribute_name": "address"})))
	denied(decide(anonymous_input("GET", {"kind": "attributes", "attribute_name": "temperature"})), 404)
}

# =============================================================================
# QUERIES AND SELECTORS (AC-10, AC-11)
# =============================================================================

test_ids_of_dataset_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "query_entities", "ids": [eid("ParkingSpot:1"), eid("ParkingSite:2")]})))
}

test_ids_of_another_dataset_denied if {
	every ids in [
		[eid("ParkingSpot:1"), foreign_eid("ParkingSpot:2")],
		[concat("", ["urn:ngsi-ld:", ds, ":"])],
		[concat("", ["urn:ngsi-ld:", ds])],
	] {
		d := decide(anonymous_input("GET", {"kind": "query_entities", "ids": ids}))
		denied(d, 400)
		startswith(d.reason, "every entity ID must start with")
	}
}

test_id_pattern_in_dataset_allowed if {
	allowed(decide(anonymous_input("GET", {"kind": "query_entities", "id_patterns": [eid("")]})))
	allowed(decide(anonymous_input("GET", {"kind": "query_entities", "id_patterns": [eid("ParkingSpot:")]})))
}

test_id_pattern_outside_dataset_denied if {
	every literal in ["", "urn:ngsi-ld:", concat("", ["urn:ngsi-ld:", ds]), foreign_eid("")] {
		d := decide(anonymous_input("GET", {"kind": "query_entities", "id_patterns": [literal]}))
		denied(d, 400)
		startswith(d.reason, "idPattern must start with ^")
	}
}

test_body_contexts if {
	allowed(decide(anonymous_input("POST", {"kind": "query_post", "contexts": [spot_context, core_context]})))
	denied(decide(anonymous_input("POST", {"kind": "query_post", "contexts": [spot_context, "https://evil.example.org/c"]})), 400)
}

test_jsonld_context if {
	pub := concat("", [public_base, "/parking-api/ngsi-ld/v1/jsonldContexts/urn:ds:parking:1.0.0:ParkingSpot"])
	r := {"kind": "subscription", "subscription": {"path_id": sid(owner, "L1"), "jsonld_context": pub}}
	allowed(decide(user_input("PATCH", r, owner)))
	r2 := {"kind": "subscription", "subscription": {"path_id": sid(owner, "L1"), "jsonld_context": "https://evil.example.org/c"}}
	d := decide(user_input("PATCH", r2, owner))
	denied(d, 400)
	d.reason == "jsonldContext is not a context of this dataset"
}

# =============================================================================
# ENTITIES OF WRITES (AC-14 to AC-20, AC-43)
# =============================================================================

entity(id, ref_id, types, attributes) := {"id": id, "ref_id": ref_id, "types": types, "attributes": attributes, "contexts": []}

write(k, e) := user_input("POST", {"kind": k, "entities": [e]}, owner)

test_create_entity_of_dataset_allowed if {
	e := entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot"], ["status", "capacity"])
	allowed(decide(write("create_entity", e)))
}

test_create_entity_with_foreign_id_denied if {
	e := entity(foreign_eid("ParkingSpot:1"), foreign_eid("ParkingSpot:1"), ["ParkingSpot"], ["status"])
	d := decide(write("create_entity", e))
	denied(d, 400)
	startswith(d.reason, "the entity ID must start with")
}

test_create_entity_with_unknown_type_denied if {
	e := entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot", "Weather"], ["status"])
	d := decide(write("create_entity", e))
	denied(d, 400)
	d.reason == "entity type Weather is not a type of this dataset"
}

test_entity_id_with_unknown_type_part_denied if {
	e := entity(eid("Weather:1"), eid("Weather:1"), ["ParkingSpot"], ["status"])
	d := decide(write("create_entity", e))
	denied(d, 400)
	startswith(d.reason, "the entity ID must have the form")
}

test_entity_id_type_part_not_in_types_denied if {
	e := entity(eid("ParkingSite:1"), eid("ParkingSite:1"), ["ParkingSpot"], ["status"])
	d := decide(write("create_entity", e))
	denied(d, 400)
	d.reason == "the type part of the entity ID (ParkingSite) is not one of the entity types of the entity"
}

test_undeclared_attribute_denied if {
	e := entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot"], ["status", "address"])
	d := decide(write("create_entity", e))
	denied(d, 400)
	d.reason == "attribute address is not defined for this dataset"
}

test_fragment_checked_against_type_in_path if {
	# PATCH /entities/{id}/attrs: no type in the body, the type comes from the ID in the path (H-6)
	ok := entity(null, eid("ParkingSite:1"), null, ["address"])
	allowed(decide(write("update_attrs", ok)))
	bad := entity(null, eid("ParkingSpot:1"), null, ["address"])
	denied(decide(write("update_attrs", bad)), 400)
}

test_entity_context_checked if {
	e := object.union(entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot"], ["status"]), {"contexts": [spot_context]})
	allowed(decide(write("create_entity", e)))
	bad := object.union(e, {"contexts": ["https://evil.example.org/c"]})
	d := decide(write("create_entity", bad))
	denied(d, 400)
	d.reason == "@context is not a context of this dataset"
}

test_batch_reports_denied_entries if {
	good := entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot"], ["status"])
	bad := entity(foreign_eid("ParkingSpot:9"), foreign_eid("ParkingSpot:9"), ["ParkingSpot"], ["status"])
	d := decide(user_input("POST", {"kind": "batch", "entities": [good, bad, good]}, owner))
	allowed(d)
	object.keys(d.entries) == {"1"}
	startswith(d.entries["1"], "the entity ID must start with")
}

test_batch_without_denied_entries if {
	good := entity(eid("ParkingSpot:1"), eid("ParkingSpot:1"), ["ParkingSpot"], ["status"])
	d := decide(user_input("POST", {"kind": "batch", "entities": [good]}, owner))
	allowed(d)
	d.entries == {}
}

# =============================================================================
# RESPONSES (H-1, AC-10, AC-41, AC-24, AC-28)
# =============================================================================

test_response_ids_of_dataset_only if {
	i := with_response(anonymous_input("GET", {"kind": "query_entities"}), {"ids": [
		eid("ParkingSpot:1"), foreign_eid("ParkingSpot:2"), eid("ParkingSite:3"),
		concat("", ["urn:ngsi-ld:", ds, ":"]),
	]})
	d := decide(i)
	allowed(d)
	d.allowed_ids == [eid("ParkingSpot:1"), eid("ParkingSite:3")]
}

test_response_subscriptions_of_owner_only if {
	ids := [
		sid(owner, "L1"), sid("someone-else", "L2"),
		concat("", ["urn:ngsi-ld:Subscription:", other_ds, ":", owner, ":L3"]),
	]
	i := with_response(user_input("GET", {"kind": "list_subscriptions"}, owner), {"subscription_ids": ids})
	decide_as(i, read_only).visible_subscriptions == [sid(owner, "L1")]
	decide_as(i, manage("DATASET", ds)).visible_subscriptions == [sid(owner, "L1"), sid("someone-else", "L2")]
}
