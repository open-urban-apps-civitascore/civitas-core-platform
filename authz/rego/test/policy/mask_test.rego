# Tests for decision log masking policy
#
# Verifies that sensitive authentication headers are masked in decision logs.

package system.log_test

import rego.v1

import data.system.log

# The mask set should contain paths for all sensitive headers

test_masks_access_token if {
	"/input/request/headers/X-Access-Token" in log.mask
}

test_masks_access_token_lowercase if {
	"/input/request/headers/x-access-token" in log.mask
}

test_masks_userinfo if {
	"/input/request/headers/X-Userinfo" in log.mask
}

test_masks_userinfo_lowercase if {
	"/input/request/headers/x-userinfo" in log.mask
}

test_masks_authorization_lowercase if {
	"/input/request/headers/authorization" in log.mask
}

test_masks_authorization_titlecase if {
	"/input/request/headers/Authorization" in log.mask
}

test_masks_ngsild_subscription_facts if {
	"/input/ngsild/request/subscription" in log.mask
	"/input/ngsild/response/subscription_ids" in log.mask
}

test_mask_count if {
	count(log.mask) == 8
}

# The owner part of subscription IDs (the user ID of the owner) in the logged decision.

subscriptions_path := "/v1/datasets/3f6c2a1e-0000-4000-8000-000000000001/api/ngsi-ld/v1/subscriptions/"

test_masks_subscription_owner_in_path if {
	path := concat("", [subscriptions_path, "urn:ngsi-ld:Subscription:5b0f3c1e-1111-4222-8333-444455556666:L1"])
	m := log.mask with input as {"input": {"request": {"path": path}}}
	{
		"op": "upsert", "path": "/input/request/path",
		"value": concat("", [subscriptions_path, "urn:ngsi-ld:Subscription:***:L1"]),
	} in m
}

test_masks_percent_encoded_subscription_owner_in_path if {
	path := concat("", [subscriptions_path, "urn%3Angsi-ld%3ASubscription%3A5b0f3c1e-1111-4222-8333-444455556666%3AL1"])
	m := log.mask with input as {"input": {"request": {"path": path}}}
	{
		"op": "upsert", "path": "/input/request/path",
		"value": concat("", [subscriptions_path, "urn%3Angsi-ld%3ASubscription%3A***%3AL1"]),
	} in m
}

test_keeps_paths_without_subscription_id if {
	m := log.mask with input as {"input": {"request": {"path": concat("", [subscriptions_path, "x"])}}}
	count([e | some e in m; is_object(e)]) == 0
}

test_masks_subscription_owner_in_reason if {
	reason := "the subscription ID must have the form urn:ngsi-ld:Subscription:5b0f3c1e-1111-4222-8333-444455556666:<localId>"
	m := log.mask with input as {"result": {"allow": false, "reason": reason}}
	{
		"op": "upsert", "path": "/result/reason",
		"value": "the subscription ID must have the form urn:ngsi-ld:Subscription:***:<localId>",
	} in m
}

test_masks_visible_subscriptions if {
	m := log.mask with input as {"result": {"allow": true, "visible_subscriptions": ["urn:ngsi-ld:Subscription:5b0f3c1e-1111-4222-8333-444455556666:L1"]}}
	"/result/visible_subscriptions" in m
}
