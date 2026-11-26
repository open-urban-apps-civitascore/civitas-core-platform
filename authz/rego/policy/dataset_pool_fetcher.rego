# CIVITAS CORE AuthZ Policy - Dataset Authorization-Attributes Fetcher
#
# To decide a single dataset request OPA needs two concrete facts about that
# dataset that only the AuthZ Repository knows:
#   1. Which datapool it belongs to (Epic 1 union inheritance), and
#   2. Whether it is flagged for open data access (anonymous payload read, ABAC).
#
# Both come from ONE endpoint — "tell me about dataset X" — returning a small
# object { "poolId": "<uuid>"|null, "openDataAccess": true|false, "status": "<lifecycle>" }
# (status: facts_rules.rego requires DATASET_RELEASE to move an AVAILABLE dataset). OPA memoizes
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

package civitas.authz.dataset_pool_fetcher

import rego.v1

import data.civitas.authz.lib.authz_repository

# Base URL of the dataset attributes endpoint, e.g.
#   http://authz-repository:8091/api/v1/dataset-pool
# The dataset id is appended: {url}/{datasetId}
#   → { "poolId": "<uuid>"|null, "openDataAccess": true|false, "status": "<lifecycle>" }
dataset_pool_url := data.config.dataset_pool_membership_url if {
	data.config.dataset_pool_membership_url
}

# attributes(dataset_id) → the dataset's authorization attributes object.
# Single source of truth for both pool_of() and is_open_data(). Undefined when:
# no URL configured, empty id, or the lookup failed/non-200 — undefined (not
# false) keeps every caller fail-secure.
attributes(dataset_id) := authz_repository.lookup(dataset_pool_url, dataset_id)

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
