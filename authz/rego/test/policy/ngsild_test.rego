# Tests for ngsild.rego: the owner rules of NGSI-LD subscriptions (spec epic-295, contract C11).
# Every rule has an allowed and a blocked case.

package civitas.ngsild_test

import rego.v1

import data.civitas.ngsild
import data.test.helpers.mock_http

ds := "3f6c2a1e-0000-4000-8000-000000000001"

other_ds := "9a8b7c6d-0000-4000-8000-000000000002"

owner := "5b0f3c1e-1111-4222-8333-444455556666"

config := {
	"dataset_id": ds,
	"anonymous_max_lifetime_seconds": 3600,
}

sid(sub, local) := concat("", ["urn:ngsi-ld:Subscription:", sub, ":", local])

# =============================================================================
# INPUT BUILDERS AND DECISIONS
# =============================================================================

anonymous_input(m, request) := {
	"request": {"method": m, "path": "/x", "headers": {}},
	"ngsild": {"config": config, "request": request},
}

user_input(m, request, sub) := object.union(
	anonymous_input(m, request),
	{"request": {"headers": {"X-Userinfo": mock_http.encode_userinfo(sub)}}},
)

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
# SUBSCRIPTIONS (AC-24 to AC-32)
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

test_subscription_not_created_through_the_platform_denied if {
	d := decide(user_input("GET", sub_request("urn:ngsi-ld:Other:1"), owner))
	denied(d, 404)
	d.reason == "the subscription is not a subscription of this API"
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

new_subscription(id) := {
	"kind": "create_subscription",
	"subscription": {"id": id, "now": 1760522400},
}

test_create_own_subscription_allowed if {
	r := new_subscription(sid(owner, "L1"))
	allowed(decide(user_input("POST", r, owner)))
}

test_create_with_invalid_user_id_denied if {
	r := new_subscription(sid("a:b", "L1"))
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
	r := new_subscription(sid("someone-else", "L1"))
	d := decide(user_input("POST", r, owner))
	denied(d, 400)
	startswith(d.reason, "the subscription ID must have the form")
}

test_create_with_bad_local_id_denied if {
	r := new_subscription(sid(owner, "L/1"))
	denied(decide(user_input("POST", r, owner)), 400)
}

test_anonymous_create_gets_maximum_lifetime if {
	r := new_subscription(sid("anonymous", "L1"))
	d := decide(anonymous_input("POST", r))
	allowed(d)
	d.max_expires_at == 1760522400 + 3600
}

test_logged_in_create_has_no_maximum_lifetime if {
	r := new_subscription(sid(owner, "L1"))
	d := decide(user_input("POST", r, owner))
	not d.max_expires_at
}

test_anonymous_create_with_owner_id_denied if {
	r := new_subscription(sid(owner, "L1"))
	denied(decide(anonymous_input("POST", r)), 400)
}

# =============================================================================
# NOTIFICATION TARGETS (AC-29, AC-30, E2, E5)
# =============================================================================

# =============================================================================
# RESPONSES (AC-24, AC-28)
# =============================================================================

test_response_subscriptions_of_owner_only if {
	ids := [
		sid(owner, "L1"), sid("someone-else", "L2"),
		"urn:ngsi-ld:Other:L3",
	]
	i := with_response(user_input("GET", {"kind": "list_subscriptions"}, owner), {"subscription_ids": ids})
	decide_as(i, read_only).visible_subscriptions == [sid(owner, "L1")]
	decide_as(i, manage("DATASET", ds)).visible_subscriptions == [sid(owner, "L1"), sid("someone-else", "L2")]
}
