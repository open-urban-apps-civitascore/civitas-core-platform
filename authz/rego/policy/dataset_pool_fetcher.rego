# CIVITAS CORE AuthZ Policy - Dataset Authorization-Attributes Fetcher
#
# To decide a single dataset request OPA needs two concrete facts about that
# dataset that only the AuthZ Repository knows:
#   1. Which datapool it belongs to (Epic 1 union inheritance), and
#   2. Whether it is flagged for open data access and available (anonymous payload read, ABAC).
#
# Both come from ONE endpoint — "tell me about dataset X" — returning a small
# object { "poolId": "<uuid>"|null, "openDataAccess": true|false, "status": "<lifecycle>",
# "available": true|false } (status: facts_rules.rego requires DATASET_RELEASE to move an AVAILABLE
# dataset). OPA memoizes
# http.send within an evaluation, so pool_of() and is_open_data() share a single
# network round-trip even though they are separate questions.
#
# Design notes:
#   - The lookup goes through lib/authz_repository.rego (timeout, optional
#     cross-evaluation caching, raise_error=false).
#   - A fetch outage must NOT abort the decision. The lookup
#     simply yields undefined, so direct/TENANT grants keep working and only the
#     pool-union and open-data branches are unavailable (fail-secure).
#   - Callers reach pool_of() only after finding a DATAPOOL-scoped assignment, and
#     is_open_data() only on an open-data-eligible read where the caller does NOT
#     already hold the permission (open_data.rego checks `not has_permission`
#     first), so users with direct/TENANT grants incur no extra request.
#
# The module keeps its historical name (dataset_pool_fetcher) to avoid churn in
# its many importers; it now answers both questions from the same response.
#
# A third question, the reverse of pool_of() — "which datasets are in this set of pools" — is
# answered by datasets_in_pools() against a separate batch endpoint on the same authz/repository
# resource, for callers that need to enumerate a DATAPOOL grant's coverage rather than check one
# dataset id they already have (see that function's own comment).

package civitas.authz.dataset_pool_fetcher

import rego.v1

import data.civitas.authz.lib.authz_repository

# Base URL of the dataset attributes endpoint, e.g.
#   http://authz-repository:8091/api/v1/dataset-pool
# The dataset id is appended: {url}/{datasetId}
#   → { "poolId": "<uuid>"|null, "openDataAccess": true|false, "status": "<lifecycle>", "available": true|false }
dataset_pool_url := data.config.dataset_pool_membership_url if {
	data.config.dataset_pool_membership_url
}

# Identifiers from caller-controlled input are validated before they become part of a URL and are
# URL-encoded on top. Dataset ids are UUIDs in production; the pattern only rules out anything
# that could change the request path ("/", "." segments, encoded characters).
_safe_id_pattern := `^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$`

# Readable Trino schema names produced by DatasetSchemaNames.
_schema_name_pattern := `^[a-z0-9_]{1,63}$`

is_safe_id(value) if {
	is_string(value)
	regex.match(_safe_id_pattern, value)
}

is_valid_schema_name(value) if {
	is_string(value)
	regex.match(_schema_name_pattern, value)
}

# The lookups below that lib/authz_repository.rego does not cover use its timeout and cache knobs.
_cache_options := {
	"force_cache": true,
	"force_cache_duration_seconds": authz_repository.cache_duration_seconds,
} if {
	authz_repository.cache_duration_seconds > 0
}

_cache_options := {} if {
	authz_repository.cache_duration_seconds <= 0
}

# attributes(dataset_id) → the dataset's authorization attributes object.
# Single source of truth for both pool_of() and is_open_data(). Undefined when:
# no URL configured, empty id, or the lookup failed/non-200 — undefined (not
# false) keeps every caller fail-secure.
attributes(dataset_id) := authz_repository.lookup(dataset_pool_url, urlquery.encode(dataset_id)) if {
	is_safe_id(dataset_id)
}

# pool_of(dataset_id) → the pool id the dataset belongs to.
# Undefined when the lookup failed or the dataset has no pool (poolId null).
pool_of(dataset_id) := pool_id if {
	pool_id := attributes(dataset_id).poolId
	pool_id != null
}

# is_open_data(dataset_id) → true iff the dataset is flagged for open data access.
# Undefined (fail-secure) when the lookup failed or the flag is absent/false.
is_open_data(dataset_id) if {
	attributes(dataset_id).openDataAccess == true
}

# is_open_and_available(dataset_id) → true only for a released dataset explicitly marked public.
is_open_and_available(dataset_id) if {
	attributes(dataset_id).openDataAccess == true
	attributes(dataset_id).available == true
}

# datasets_in_pools(pool_ids) → the deduplicated union of dataset ids across every given pool.
# The reverse of pool_of(): a caller enumerating "which datasets does this DATAPOOL grant cover"
# (e.g. the schema-listing rule of the dashboard service) doesn't yet know the dataset ids to ask pool_of() about
# one at a time — this resolves the whole set in one round-trip instead.
#
# No caching: the requested pool-id set differs
# per call, so per-call caching would rarely hit. raise_error=false: a fetch outage yields
# undefined, not an empty set, so a caller must treat "undefined" as "unknown," not "no datasets."
datasets_in_pools(pool_ids) := ids if {
	dataset_pool_url
	count(pool_ids) > 0
	response := http.send({
		"method": "POST",
		"url": concat("", [dataset_pool_url, "/datasets"]),
		"timeout": authz_repository.request_timeout,
		"headers": {"Accept": "application/json", "Content-Type": "application/json"},
		"body": {"poolIds": pool_ids},
		"raise_error": false,
	})
	response.status_code == 200
	ids := response.body.datasetIds
}

# attributes_for_schema(schema) → the authorization attributes of the dataset whose static name is
# this schema, with its datasetId. The static name does not expose the dataset UUID, so OPA must
# resolve it before checking permissions.
attributes_for_schema(schema) := body if {
	dataset_pool_url
	is_valid_schema_name(schema)
	response := http.send(object.union(
		{
			"method": "GET",
			"url": concat("", [dataset_pool_url, "/schema/", urlquery.encode(schema)]),
			"timeout": authz_repository.request_timeout,
			"headers": {"Accept": "application/json"},
			"raise_error": false,
		},
		_cache_options,
	))
	response.status_code == 200
	body := response.body
}

dataset_id_for_schema(schema) := attributes_for_schema(schema).datasetId

# schemas is used only for a tenant-wide DATASET_PAYLOAD_READ listing. Individual assignments
# continue to resolve only their candidate dataset IDs.
schemas := result if {
	dataset_pool_url
	response := http.send(object.union(
		{
			"method": "GET",
			"url": concat("", [dataset_pool_url, "/schemas"]),
			"timeout": authz_repository.request_timeout,
			"headers": {"Accept": "application/json"},
			"raise_error": false,
		},
		_cache_options,
	))
	response.status_code == 200
	result := response.body
}
