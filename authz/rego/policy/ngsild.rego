# CIVITAS CORE AuthZ Policy - NGSI-LD guard decisions
#
# Spec epic-295 (lean variant), section 11.0 and 11.4, decision D10; contract C11.
#
# The APISIX plugin ngsi-ld-guard is the PEP of an NGSI-LD route. It parses and normalizes each
# request and sends the facts of the request and the configuration of the route (C3) to this
# policy. This policy decides:
#   - the boundary between Datasets: the Dataset in every entity and subscription ID,
#   - the closed world of the Dataset: entity types, attributes, @context documents,
#   - joinLevel, the switches "history", "Enable data writes" and "Enable subscriptions",
#   - the rules of subscriptions: owner or manager, notification target, lifetime,
#   - which entities and subscriptions of a broker response the client gets.
# The `opa` plugin decides the Permission before (package civitas.authz). The plugin parses,
# validates the form and the values, rewrites, and enforces this decision.
#
# Input (C11):
#   input.request.method, input.request.path, input.request.headers (X-Userinfo only)
#   input.ngsild.config    the plugin configuration of the route (C3, without broker URL)
#   input.ngsild.request   the facts of the request (see the rules below)
#   input.ngsild.response  the facts of a broker response (second call only)
# The input holds no attribute values and no query values. mask.rego masks the owner part of
# subscription IDs in the decision log.
#
# Result: decision = {"allow": true, "entries": {...}, ...} or
#         decision = {"allow": false, "status": <HTTP status>, "reason": "..."}

package civitas.ngsild

import rego.v1

import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.user_context_fetcher

cfg := input.ngsild.config

req := input.ngsild.request

ds := cfg.dataset_id

entity_prefix := concat("", ["urn:ngsi-ld:", ds, ":"])

subscription_prefix := concat("", ["urn:ngsi-ld:Subscription:", ds, ":"])

method := input.request.method

kind := req.kind

# Facts that a rule needs; a missing fact is null, so that the rule fails closed.
fact(path) := object.get(req, path, null)

# =============================================================================
# DECISION
# =============================================================================

# The violation with the lowest order wins. The order follows the order of the checks of the
# plugin before D10, so that the status codes stay the same.
ordered_violations := sort([[v.order, v.status, v.reason] | some v in violations])

default decision := {"allow": false, "status": 403, "reason": "default_deny"}

decision := {"allow": false, "status": first[1], "reason": first[2]} if {
	count(violations) > 0
	first := ordered_violations[0]
}

decision := object.union(
	{"allow": true, "entries": denied_entries},
	extras,
) if {
	count(violations) == 0
}

extras := object.union_n([
	expires_extra,
	response_ids_extra,
	response_subscriptions_extra,
])

default expires_extra := {}

# Anonymous subscriptions live at most anonymous_max_lifetime_seconds (AC-31). The plugin sets
# expiresAt to this value when the client sends none or a later one.
expires_extra := {"max_expires_at": req.subscription.now + cfg.anonymous_max_lifetime_seconds} if {
	kind == "create_subscription"
	anonymous
}

default response_ids_extra := {}

# Second call: the entity IDs of a broker response that the client may see (H-1, AC-10, AC-41).
response_ids_extra := {"allowed_ids": [id | some id in input.ngsild.response.ids; own_entity_id(id)]} if {
	input.ngsild.response.ids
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
# IDS, TYPES, ATTRIBUTES, CONTEXTS
# =============================================================================

own_entity_id(id) if {
	is_string(id)
	startswith(id, entity_prefix)
	count(id) > count(entity_prefix)
}

types := {t.type | some t in cfg.entity_types}

# The type part of an entity ID urn:ngsi-ld:<ds>:<entityType>:<localId> (C1).
type_of_id(id) := t if {
	own_entity_id(id)
	rest := substring(id, count(entity_prefix), -1)
	match := regex.find_all_string_submatch_n(`(?s)^([^:]+):.`, rest, 1)
	t := match[0][1]
}

declared(name, type_names) if {
	some t in cfg.entity_types
	t.type in type_names
	t.attributes[name]
}

type_contexts := {t.context_url | some t in cfg.entity_types; is_string(t.context_url); t.context_url != ""}

internal_base := cfg.context_internal_base

# Context ID <URN of the Data structure version>:<entity type> -> internal @context URL (D1, D8).
context_ids[id] := url if {
	is_string(internal_base)
	internal_base != ""
	some url in type_contexts
	startswith(url, concat("", [internal_base, "/"]))
	id := substring(url, count(internal_base) + 1, -1)
	id != ""
	not contains(id, "/")
}

valid_slug(s) if {
	is_string(s)
	count(s) <= 32
	regex.match(`^([a-z0-9]|[a-z0-9][a-z0-9-]*[a-z0-9])$`, s)
}

# Accepted @context URLs: the core context, the internal URL of an entity type of the Dataset,
# and the public URL of such a context below any named API of the Dataset (D1).
allowed_context(url) if {
	is_string(url)
	url == cfg.core_context
}

allowed_context(url) if {
	is_string(url)
	url in type_contexts
}

allowed_context(url) if {
	is_string(url)
	pub := cfg.context_public_base
	is_string(pub)
	pub != ""
	startswith(url, concat("", [pub, "/"]))
	rest := substring(url, count(pub) + 1, -1)
	match := regex.find_all_string_submatch_n(`^([^/?#]+)/ngsi-ld/v1/jsonldContexts/([^/?#]+)$`, rest, 1)
	valid_slug(match[0][1])
	context_ids[match[0][2]]
}

# =============================================================================
# VIOLATIONS OF THE REQUEST
# =============================================================================

temporal_kinds := {"temporal_query", "temporal_entity", "temporal_query_post"}

write_kinds := {
	"create_entity", "replace_entity", "merge_entity", "append_attrs", "update_attrs",
	"patch_attr", "replace_attr", "delete_entity", "delete_attr", "batch",
}

# 10: the Dataset in the path is the Dataset of the route.
violations contains {"order": 10, "status": 404, "reason": "dataset in the path does not match the route"} if {
	req.path_dataset != ds
}

# 12: the context of the Link header.
violations contains {"order": 12, "status": 400, "reason": "the @context link is not a context of this dataset"} if {
	is_string(req.link_context)
	not allowed_context(req.link_context)
}

# 14: joinLevel (AC-42).
violations contains {"order": 14, "status": 400, "reason": sprintf("joinLevel must not be above %d", [cfg.max_join_level])} if {
	is_number(req.join_level)
	req.join_level > cfg.max_join_level
}

# 20, 30: the history switch and the read-only Temporal API (AC-21 to AC-23).
violations contains {"order": 20, "status": 503, "reason": "the history is not available for this dataset"} if {
	kind in temporal_kinds
	not cfg.history_enabled == true
}

violations contains {"order": 30, "status": 405, "reason": "the temporal API is read-only"} if {
	kind in {"temporal_query", "temporal_entity"}
	method != "GET"
}

violations contains {"order": 30, "status": 405, "reason": "the temporal API is read-only"} if {
	kind == "temporal_query_post"
	method != "POST"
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

violations contains {"order": 42, "status": 404, "reason": "the subscription is not in this dataset"} if {
	kind == "subscription"
	not anonymous
	not subscription_of_dataset(fact(["subscription", "path_id"]))
}

violations contains {"order": 44, "status": 404, "reason": "the subscription belongs to another client"} if {
	kind == "subscription"
	not anonymous
	subscription_of_dataset(req.subscription.path_id)
	not own_subscription(req.subscription.path_id)
	not manager
}

subscription_of_dataset(id) if {
	is_string(id)
	startswith(id, subscription_prefix)
}

own_subscription(id) if {
	valid_owner
	startswith(id, own_subscription_prefix)
}

visible_subscription(id) if {
	subscription_of_dataset(id)
	own_subscription(id)
}

visible_subscription(id) if {
	subscription_of_dataset(id)
	manager
}

# 46: "Enable data writes" (AC-50, AC-51): no write through the API when off. Reads stay.
violations contains {"order": 46, "status": 403, "reason": "data writes are not enabled for this API"} if {
	kind in write_kinds
	not cfg.writes_enabled == true
}

# 50: "Enable subscriptions" (AC-55): no create and no change when off.
violations contains {"order": 50, "status": 403, "reason": "subscriptions are not enabled for this API"} if {
	subscription_change
	not cfg.subscriptions_enabled == true
}

subscription_change if kind == "create_subscription"

subscription_change if {
	kind == "subscription"
	method == "PATCH"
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

# 60: the resource in the path.
violations contains {"order": 60, "status": 404, "reason": "the entity is not in this dataset"} if {
	req.path_id != null
	not own_entity_id(req.path_id)
}

violations contains {"order": 60, "status": 404, "reason": "the @context is not a context of this dataset"} if {
	kind == "serve_context"
	not context_ids[fact(["context_id"])]
}

violations contains {"order": 60, "status": 404, "reason": "the entity type is not in this dataset"} if {
	kind == "types"
	req.type_name != null
	not req.type_name in types
}

violations contains {"order": 60, "status": 404, "reason": "the attribute is not in this dataset"} if {
	kind == "attributes"
	req.attribute_name != null
	not declared(req.attribute_name, types)
}

# 70, 72: the scope of queries and entity selectors (AC-10, AC-11).
violations contains {"order": 70, "status": 400, "reason": concat("", ["every entity ID must start with ", entity_prefix])} if {
	some id in req.ids
	not own_entity_id(id)
}

violations contains {"order": 72, "status": 400, "reason": concat("", ["idPattern must start with ^", entity_prefix])} if {
	some literal in req.id_patterns
	not id_pattern_in_dataset(literal)
}

# The literal start of an idPattern (after '^', with \: and \- unescaped) must hold the whole
# prefix of the Dataset. The plugin checks the syntax of the rest and wraps it.
id_pattern_in_dataset(literal) if {
	is_string(literal)
	startswith(literal, entity_prefix)
}

# 74, 76: the @context of a query or subscription body, and jsonldContext (Q23).
violations contains {"order": 74, "status": 400, "reason": "@context is not a context of this dataset"} if {
	some url in req.contexts
	not allowed_context(url)
}

violations contains {"order": 76, "status": 400, "reason": "jsonldContext is not a context of this dataset"} if {
	is_string(req.subscription.jsonld_context)
	not allowed_context(req.subscription.jsonld_context)
}

# 80: the entity of a single write (AC-14 to AC-20, AC-43). A batch reports them per entry.
violations contains {"order": 80 + v.order, "status": 400, "reason": v.reason} if {
	kind != "batch"
	some i, _ in req.entities
	v := first_entity_violation(i)
}

# 85: the ID of a new subscription (C2).
violations contains {"order": 85, "status": 400, "reason": concat("", ["the subscription ID must have the form ", own_subscription_prefix, "<localId>"])} if {
	kind == "create_subscription"
	owner
	not own_new_subscription_id(fact(["subscription", "id"]))
}

own_new_subscription_id(id) if {
	is_string(id)
	startswith(id, own_subscription_prefix)
	regex.match(`^[A-Za-z0-9._~-]+$`, substring(id, count(own_subscription_prefix), -1))
}

# 90: the notification target (AC-29, AC-30, E2, E5).
violations contains {"order": 90, "status": 403, "reason": reason} if {
	is_string(req.subscription.target)
	reason := target_violation(req.subscription.target, req.subscription.addresses)
	reason != false
}

# =============================================================================
# ENTITIES (single writes and batch entries)
# =============================================================================

# One entity of req.entities: {"id", "ref_id", "types", "attributes", "contexts"}.
#   id          the ID in the body (or null)
#   ref_id      the ID that names the entity type: the body ID, else the ID in the path
#   types       the entity types in the body (or null)
#   attributes  the attribute names in the body
#   contexts    the @context URLs in the body
entity_violations(i) := {v |
	e := req.entities[i]
	some v in entity_checks(e)
}

entity_checks(e) := {v |
	some v in [
		{"order": 1, "reason": "@context is not a context of this dataset", "bad": entity_bad_context(e)},
		{"order": 2, "reason": concat("", ["the entity ID must start with ", entity_prefix]), "bad": entity_bad_id(e)},
		{"order": 3, "reason": entity_bad_type_reason(e), "bad": entity_bad_type(e)},
		{"order": 4, "reason": concat("", ["the entity ID must have the form ", entity_prefix, "<entityType>:<id> with an entity type of this dataset"]), "bad": entity_bad_id_type(e)},
		{"order": 5, "reason": sprintf("the type part of the entity ID (%s) is not one of the entity types of the entity", [entity_id_type_or_empty(e)]), "bad": entity_id_type_not_in_types(e)},
		{"order": 6, "reason": sprintf("attribute %s is not defined for this dataset", [entity_first_undeclared(e)]), "bad": entity_has_undeclared(e)},
	]
	v.bad == true
}

first_entity_violation(i) := {"order": v[0], "reason": v[1]} if {
	list := sort([[v.order, v.reason] | some v in entity_violations(i)])
	count(list) > 0
	v := list[0]
}

default entity_bad_context(_) := false

entity_bad_context(e) if {
	some url in e.contexts
	not allowed_context(url)
}

default entity_bad_id(_) := false

entity_bad_id(e) if {
	e.id != null
	not own_entity_id(e.id)
}

entity_types(e) := {t | some t in e.types} if is_array(e.types)

default entity_bad_type(_) := false

entity_bad_type(e) if {
	some t in entity_types(e)
	not t in types
}

entity_bad_type_reason(e) := sprintf("entity type %v is not a type of this dataset", [t]) if {
	unknown := sort([t | some t in entity_types(e); not t in types])
	t := unknown[0]
} else := "entity type is not a type of this dataset"

default entity_bad_id_type(_) := false

entity_bad_id_type(e) if {
	is_string(e.ref_id)
	not type_of_id(e.ref_id) in types
}

entity_id_type_or_empty(e) := t if {
	t := type_of_id(e.ref_id)
} else := ""

default entity_id_type_not_in_types(_) := false

entity_id_type_not_in_types(e) if {
	t := type_of_id(e.ref_id)
	count(entity_types(e)) > 0
	not t in entity_types(e)
}

# The types an attribute is checked against: the types of the body, else the type in the ID
# (H-6), else all types of the Dataset.
effective_types(e) := entity_types(e) if {
	count(entity_types(e)) > 0
} else := {type_of_id(e.ref_id)} if {
	type_of_id(e.ref_id)
} else := types

undeclared_attributes(e) := sort([name |
	some name in e.attributes
	not declared(name, effective_types(e))
])

default entity_has_undeclared(_) := false

entity_has_undeclared(e) if count(undeclared_attributes(e)) > 0

entity_first_undeclared(e) := undeclared_attributes(e)[0] if {
	count(undeclared_attributes(e)) > 0
} else := ""

# Batch entries that the plugin reports as errors in the 207 result: index -> reason.
denied_entries[sprintf("%d", [i])] := v.reason if {
	kind == "batch"
	some i, _ in req.entities
	v := first_entity_violation(i)
}

# =============================================================================
# NOTIFICATION TARGETS (E2, E5; contract section 10)
# =============================================================================

default_ports := {"http": 80, "https": 443}

# Parses an absolute http(s) URL. `wildcard` permits '*' in the host (allowlist entries). Same
# rules as rules.lua parse_url; undefined when the URL is not valid.
parse_url(u, wildcard) := result if {
	is_string(u)
	count(u) <= 2048
	not regex.match(`[\s\x00-\x1f\x7f\\]`, u)
	m := regex.find_all_string_submatch_n(`(?s)^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$`, u, 1)
	scheme := lower(m[0][1])
	default_ports[scheme]
	rest := m[0][2]
	authority := regex.find_n(`^[^/?#]*`, rest, 1)[0]
	path := substring(rest, count(authority), -1)
	not contains(authority, "@")
	not contains(authority, "%")
	hp := host_port(authority)
	host := lower(hp.host)
	host != ""
	host_chars_ok(host, wildcard)
	port_ok(hp.port)
	path_only := regex.find_n(`^[^?#]*`, path, 1)[0]
	result := {
		"scheme": scheme,
		"host": host,
		"port": hp.port,
		"effective_port": effective_port(hp.port, scheme),
		"path": non_empty_path(path_only),
	}
}

host_port(authority) := {"host": m[0][1], "port": port} if {
	startswith(authority, "[")
	m := regex.find_all_string_submatch_n(`^(\[[^\]]+\])(.*)$`, authority, 1)
	port := bracket_port(m[0][2])
}

host_port(authority) := {"host": m[0][1], "port": to_number(m[0][2])} if {
	not startswith(authority, "[")
	m := regex.find_all_string_submatch_n(`^([^:]*):([0-9]+)$`, authority, 1)
	count(m) == 1
}

host_port(authority) := {"host": authority, "port": null} if {
	not startswith(authority, "[")
	not contains(authority, ":")
}

bracket_port(s) := null if s == ""

bracket_port(s) := to_number(m[0][1]) if {
	m := regex.find_all_string_submatch_n(`^:([0-9]+)$`, s, 1)
	count(m) == 1
}

host_chars_ok(host, _) if startswith(host, "[")

host_chars_ok(host, false) if {
	not startswith(host, "[")
	regex.match(`^[a-z0-9.-]+$`, host)
}

host_chars_ok(host, true) if {
	not startswith(host, "[")
	regex.match(`^[a-z0-9.*-]+$`, host)
}

port_ok(p) if p == null

port_ok(p) if {
	is_number(p)
	p >= 1
	p <= 65535
}

effective_port(p, scheme) := default_ports[scheme] if p == null

effective_port(p, _) := p if p != null

non_empty_path(p) := "/" if p == ""

non_empty_path(p) := p if p != ""

# A path with traversal or encoded dots or backslashes.
has_traversal(path) if regex.match(`/\.\.?(/|$)`, lower(path))

has_traversal(path) if contains(path, "..")

has_traversal(path) if regex.match(`%2[ef]|%5c`, lower(path))

has_traversal(path) if contains(path, `\`)

# Canonical dotted decimal IPv4 (no leading zeros).
ipv4_literal(host) if regex.match(`^((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])$`, host)

ip_literal(host) if startswith(host, "[")

ip_literal(host) if ipv4_literal(host)

ipv4_blocked_ranges := [
	"0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
	"172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
	"198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
]

# IPv4-mapped addresses (::ffff:0:0/96) are checked with ipv6_mapped below: Go treats a /96 IPv6
# network of that form as 0.0.0.0/0 for IPv4 addresses.
ipv6_blocked_ranges := [
	"::/96", "::ffff:0:0:0/96", "fc00::/7", "fe80::/9", "ff00::/8", "64:ff9b::/32",
	"100::/64", "2001:db8::/32", "2001::/32", "2002::/16",
]

ipv4_blocked(addr) if {
	some r in ipv4_blocked_ranges
	net.cidr_contains(r, addr)
}

# An IPv6 address in the IPv4-mapped form (::ffff:a.b.c.d).
ipv6_mapped(addr) if net.cidr_contains("0.0.0.0/0", addr)

valid_ipv6(addr) if {
	contains(addr, ":")
	regex.match(`^[0-9a-f:.]+$`, addr)
	net.cidr_contains("::/0", addr)
}

valid_ipv6(addr) if {
	contains(addr, ":")
	regex.match(`^[0-9a-f:.]+$`, addr)
	ipv6_mapped(addr)
}

ipv6_blocked(addr) if ipv6_mapped(addr)

ipv6_blocked(addr) if {
	some r in ipv6_blocked_ranges
	net.cidr_contains(r, addr)
}

# One resolved address (A or AAAA answer). An address that cannot be parsed counts as blocked.
address_blocked(addr) if not is_string(addr)

address_blocked(addr) if {
	ipv4_literal(addr)
	ipv4_blocked(addr)
}

address_blocked(addr) if {
	is_string(addr)
	not ipv4_literal(addr)
	not valid_ipv6(lower(addr))
}

address_blocked(addr) if {
	is_string(addr)
	valid_ipv6(lower(addr))
	ipv6_blocked(lower(addr))
}

blocked_suffixes := [
	".localhost", ".svc", ".cluster.local", ".local", ".internal", ".localdomain",
	".home.arpa", ".in-addr.arpa", ".ip6.arpa",
]

# The reason why the broker must never call `host`, or false.
host_forbidden(host) := "invalid IPv6 address" if {
	startswith(host, "[")
	not valid_ipv6(trim_brackets(host))
} else := "the target is in a private or reserved IPv6 range" if {
	startswith(host, "[")
	ipv6_blocked(trim_brackets(host))
} else := false if {
	startswith(host, "[")
} else := "the host name is not allowed" if {
	endswith(host, ".")
} else := "the host name is not allowed" if {
	contains(host, "..")
} else := "localhost is not allowed" if {
	host == "localhost"
} else := "cluster-internal or local names are not allowed" if {
	some s in blocked_suffixes
	endswith(host, s)
} else := "single-label host names are not allowed" if {
	not contains(host, ".")
} else := "the target is in a private or reserved IPv4 range" if {
	ipv4_literal(host)
	ipv4_blocked(host)
} else := false if {
	ipv4_literal(host)
} else := "IPv4 addresses must be in dotted decimal form" if {
	regex.match(`(^|\.)([0-9]+|0x[0-9a-f]*)$`, host)
} else := false

trim_brackets(host) := substring(host, 1, count(host) - 2)

# One allowlist entry (E5): scheme://host[:port][/path]; a '*' in the host is a whole label and
# matches one or more whole labels. Undefined when the entry is not valid.
allowlist_entry(entry) := object.union(parsed, {"host_pattern": host_pattern(parsed.host)}) if {
	parsed := parse_url(entry, true)
	not has_traversal(parsed.path)
	labels := split(parsed.host, ".")
	every l in labels {
		l != ""
		valid_wildcard_label(l)
	}
}

valid_wildcard_label(l) if l == "*"

valid_wildcard_label(l) if not contains(l, "*")

host_pattern(host) := concat("", ["^", concat(`\.`, [label_pattern(l) | some l in split(host, ".")]), "$"])

label_pattern(l) := `[^.]+(\.[^.]+)*` if l == "*"

# A literal label, with the regular expression characters quoted.
label_pattern(l) := strings.replace_n(
	{
		".": `\.`, "+": `\+`, "?": `\?`, "(": `\(`, ")": `\)`, "[": `\[`, "]": `\]`,
		"{": `\{`, "}": `\}`, "|": `\|`, "^": `\^`, "$": `\$`,
	},
	l,
) if {
	l != "*"
}

# An entry is valid when it parses and its host is not forbidden; only then can it allow a
# target. A '*' label counts as a normal label for the host check (shared test vectors, G-14).
valid_allowlist_entry(entry) if {
	e := allowlist_entry(entry)
	host_forbidden(e.host) == false
}

entry_matches(target, entry) if {
	e := allowlist_entry(entry)
	scheme_matches(target.scheme, e.scheme)
	regex.match(e.host_pattern, target.host)
	port_matches(target, e)
	path_matches(target.path, e.path)
}

scheme_matches(target, entry) if target == entry

scheme_matches(target, entry) if {
	target == "https"
	entry == "http"
}

port_matches(target, e) if {
	e.port != null
	target.effective_port == e.port
}

port_matches(target, e) if {
	e.port == null
	target.port == null
}

port_matches(target, e) if {
	e.port == null
	target.port == default_ports[target.scheme]
}

path_matches(_, ep) if ep == "/"

path_matches(path, ep) if {
	ep != "/"
	endswith(ep, "/")
	startswith(path, ep)
}

path_matches(path, ep) if {
	ep != "/"
	not endswith(ep, "/")
	path == ep
}

path_matches(path, ep) if {
	ep != "/"
	not endswith(ep, "/")
	startswith(path, concat("", [ep, "/"]))
}

# The reason why the broker must not send notifications to `uri`, or false. `addresses` are the
# A and AAAA answers for the host, or null when the plugin did not resolve it.
target_violation(uri, addresses) := reason if {
	reason := static_target_violation(uri, cfg.notification_allowlist)
	reason != false
} else := "notification target: the host name cannot be resolved" if {
	resolve_targets
	t := parse_url(uri, false)
	not ip_literal(t.host)
	not resolved(addresses)
} else := "notification target: the host name resolves to a private or reserved address" if {
	resolve_targets
	t := parse_url(uri, false)
	not ip_literal(t.host)
	some a in addresses
	address_blocked(a)
} else := false

default resolve_targets := true

resolve_targets := false if cfg.resolve_targets == false

resolved(addresses) if {
	is_array(addresses)
	count(addresses) > 0
}

# The checks without DNS: URL, traversal, forbidden host, allowlist.
static_target_violation(uri, allowlist) := "notification target: invalid URL" if {
	not parse_url(uri, false)
} else := "notification target: path traversal is not allowed" if {
	has_traversal(parse_url(uri, false).path)
} else := concat("", ["notification target: ", reason]) if {
	reason := host_forbidden(parse_url(uri, false).host)
	reason != false
} else := "notification target is not in the allowlist of the dataset" if {
	t := parse_url(uri, false)
	not target_in_allowlist(t, allowlist)
} else := false

target_in_allowlist(target, allowlist) if {
	some entry in allowlist
	entry_matches(target, entry)
}

# The target rules without DNS for a given allowlist (shared test vectors, G-14).
target_allowed(uri, allowlist) if {
	t := parse_url(uri, false)
	not has_traversal(t.path)
	host_forbidden(t.host) == false
	target_in_allowlist(t, allowlist)
}
