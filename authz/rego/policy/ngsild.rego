# CIVITAS CORE AuthZ Policy - NGSI-LD subscription owners
#
# Spec epic-295 (lean variant), section 11.0 and 11.4; contract C11.
#
# Each Dataset is one tenant of the broker: the route sets the tenant, so a request reaches only
# the data of its Dataset. The `opa` plugin decides the Permission on the Dataset of the path
# before (package civitas.authz, providers/frost_server.rego), with the switches "Enable data
# writes" and "Enable subscriptions" of the named API.
#
# The APISIX plugin ngsi-ld-guard checks the form and the content of every request itself (input
# validation: entity types, attributes, @context, notification targets). It asks this policy only
# for subscription requests, and only who may use which subscription:
#   - an anonymous client only creates subscriptions,
#   - a client reads, changes and deletes its own subscriptions, a manager
#     (DATASET_SUBSCRIPTION_MANAGE) all subscriptions of the Dataset,
#   - the ID of a new subscription names its owner,
#   - an anonymous subscription lives at most anonymous_max_lifetime_seconds,
#   - which subscriptions of a broker page the client sees.
#
# Input (C11):
#   input.request.method, input.request.path, input.request.headers (X-Userinfo only)
#   input.ngsild.config    {dataset_id, anonymous_max_lifetime_seconds}
#   input.ngsild.request   {kind, subscription: {path_id, id, now}}
#   input.ngsild.response  {subscription_ids} (second call of GET /subscriptions only)
# mask.rego masks the subscription facts in the decision log: subscription IDs hold the owner.
#
# Result: decision = {"allow": true, ...} or
#         decision = {"allow": false, "status": <HTTP status>, "reason": "..."}

package civitas.ngsild

import rego.v1

import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.user_context_fetcher

cfg := input.ngsild.config

req := input.ngsild.request

ds := cfg.dataset_id

subscription_prefix := "urn:ngsi-ld:Subscription:"

kind := req.kind

# Facts that a rule needs; a missing fact is null, so that the rule fails closed.
fact(path) := object.get(req, path, null)

# =============================================================================
# DECISION
# =============================================================================

# The violation with the lowest order wins.
ordered_violations := sort([[v.order, v.status, v.reason] | some v in violations])

default decision := {"allow": false, "status": 403, "reason": "default_deny"}

decision := {"allow": false, "status": first[1], "reason": first[2]} if {
	count(violations) > 0
	first := ordered_violations[0]
}

decision := object.union({"allow": true}, extras) if {
	count(violations) == 0
}

extras := object.union(expires_extra, response_subscriptions_extra)

default expires_extra := {}

# Anonymous subscriptions live at most anonymous_max_lifetime_seconds (AC-31). The plugin sets
# expiresAt to this value when the client sends none or a later one.
expires_extra := {"max_expires_at": req.subscription.now + cfg.anonymous_max_lifetime_seconds} if {
	kind == "create_subscription"
	anonymous
}

default response_subscriptions_extra := {}

# Second call: the subscriptions of a broker page that the client may see (AC-24, AC-28).
response_subscriptions_extra := {"visible_subscriptions": [id |
	some id in input.ngsild.response.subscription_ids
	visible_subscription(id)
]} if {
	input.ngsild.response.subscription_ids
}

# =============================================================================
# IDENTITY AND MANAGER
# =============================================================================

default anonymous := true

anonymous := false if user_context_fetcher.has_external_id

sub := user_context_fetcher.external_id

# The owner is part of the subscription ID (C2) and is compared as a prefix: no ':' in it, and a
# logged-in user must not be named "anonymous".
default valid_owner := false

valid_owner if {
	not anonymous
	is_string(sub)
	sub != "anonymous"
	count(sub) <= 255
	regex.match(`^[A-Za-z0-9._-]+$`, sub)
}

owner := "anonymous" if anonymous

owner := sub if valid_owner

own_subscription_prefix := concat("", [subscription_prefix, owner, ":"])

# DATASET_SUBSCRIPTION_MANAGE on the Dataset of the route: for the Tenant, unscoped, the Dataset
# or its Data pool (same scopes as permission_eval for a Dataset resource).
default manager := false

manager if {
	not anonymous
	some group in user_context_fetcher.user_context.groups
	some assignment in group.assignments
	"DATASET_SUBSCRIPTION_MANAGE" in assignment.permissions
	manager_scope(assignment)
}

manager_scope(assignment) if assignment.scopeType == "TENANT"

manager_scope(assignment) if assignment.scopeType == null

manager_scope(assignment) if {
	assignment.scopeType == "DATASET"
	assignment.scopeId == ds
}

manager_scope(assignment) if {
	assignment.scopeType == "DATAPOOL"
	assignment.scopeId == dataset_pool_fetcher.pool_of(ds)
}

# =============================================================================
# SUBSCRIPTIONS
# =============================================================================

# A subscription that a client created through the platform: urn:ngsi-ld:Subscription:<owner>:<localId>.
platform_subscription(id) if {
	is_string(id)
	startswith(id, subscription_prefix)
}

own_subscription(id) if {
	valid_owner
	startswith(id, own_subscription_prefix)
}

visible_subscription(id) if {
	platform_subscription(id)
	own_subscription(id)
}

visible_subscription(id) if {
	platform_subscription(id)
	manager
}

own_new_subscription_id(id) if {
	is_string(id)
	startswith(id, own_subscription_prefix)
	regex.match(`^[A-Za-z0-9._~-]+$`, substring(id, count(own_subscription_prefix), -1))
}

# 40 to 44: access to one subscription and to the list (AC-24 to AC-28, AC-32).
violations contains {"order": 40, "status": 403, "reason": "anonymous clients can only create subscriptions"} if {
	kind == "subscription"
	anonymous
}

violations contains {"order": 40, "status": 403, "reason": "anonymous clients cannot list subscriptions"} if {
	kind == "list_subscriptions"
	anonymous
}

violations contains {"order": 42, "status": 404, "reason": "the subscription is not a subscription of this API"} if {
	kind == "subscription"
	not anonymous
	not platform_subscription(fact(["subscription", "path_id"]))
}

violations contains {"order": 44, "status": 404, "reason": "the subscription belongs to another client"} if {
	kind == "subscription"
	not anonymous
	platform_subscription(req.subscription.path_id)
	not own_subscription(req.subscription.path_id)
	not manager
}

# 55: the user ID must fit into a subscription ID.
violations contains {"order": 55, "status": 403, "reason": "the user ID cannot be used in a subscription ID"} if {
	kind == "create_subscription"
	not anonymous
	not valid_owner
}

violations contains {"order": 55, "status": 403, "reason": "the user ID cannot be used in a subscription ID"} if {
	kind == "list_subscriptions"
	not anonymous
	not valid_owner
	not manager
}

# 85: the ID of a new subscription (C2).
violations contains {"order": 85, "status": 400, "reason": concat("", ["the subscription ID must have the form ", own_subscription_prefix, "<localId>"])} if {
	kind == "create_subscription"
	owner
	not own_new_subscription_id(fact(["subscription", "id"]))
}
