# CIVITAS CORE AuthZ Policy - Dashboard-Dataset Resolution Fetcher
#
# Resolves which Civitas dataset a rendering-engine dashboard belongs to, by the engine's own
# dashboard id (externalDashboardId) — the platform's own Dashboard.dataSet
# relationship is the system of record, not a copy of the dataset id stored in the dashboard's
# own metadata (e.g. the engine's dashboard metadata, which is only as reliable as that engine's own
# write path and schema validation).
#
#   civitas_dataset_id_of(id) → GET {url}/{id} → {"civitasDatasetId": "<uuid>"|absent}
#
# Design notes (mirrors dataset_pool_fetcher.rego):
#   - raise_error=false: a fetch outage must NOT abort the decision — the lookup simply yields
#     undefined, so the caller's permission check fails closed (fail-secure).
#   - Supports cross-evaluation caching (same config knobs as dataset_pool_fetcher and
#     user_context_fetcher).
package civitas.authz.dashboard_dataset_fetcher

import rego.v1

# Base URL of the dashboard-dataset endpoint, e.g.
#   http://authz-repository:8091/api/v1/dashboard-dataset
dashboard_dataset_url := data.config.dashboard_dataset_url if {
	data.config.dashboard_dataset_url
}

# Shares the same config knobs as dataset_pool_fetcher/user_context_fetcher.
default request_timeout := "5s"

request_timeout := data.config.authz_request_timeout if {
	data.config.authz_request_timeout
}

default cache_duration_seconds := 0

cache_duration_seconds := data.config.authz_cache_duration_seconds if {
	data.config.authz_cache_duration_seconds
}

# Dashboard ids of the dashboard service are positive integers. Anything else is rejected before it can become
# part of the request URL.
_external_dashboard_id_pattern := `^[0-9]{1,18}$`

is_valid_external_dashboard_id(value) if {
	is_string(value)
	regex.match(_external_dashboard_id_pattern, value)
}

_cache_options := {"force_cache": true, "force_cache_duration_seconds": cache_duration_seconds} if {
	cache_duration_seconds > 0
}

_cache_options := {} if {
	cache_duration_seconds <= 0
}

# attributes(external_dashboard_id) → the dashboard's resolution response.
# Undefined when: no URL configured, invalid id, or the lookup failed/non-200 (fail-secure).
attributes(external_dashboard_id) := body if {
	dashboard_dataset_url
	is_valid_external_dashboard_id(external_dashboard_id)
	response := http.send(object.union(
		{
			"method": "GET",
			"url": concat("", [dashboard_dataset_url, "/", urlquery.encode(external_dashboard_id)]),
			"timeout": request_timeout,
			"headers": {"Accept": "application/json"},
			"raise_error": false,
		},
		_cache_options,
	))
	response.status_code == 200
	body := response.body
}

# civitas_dataset_id_of(external_dashboard_id) → the dataset id the dashboard belongs to.
# Undefined when the lookup failed or the dashboard is unknown.
civitas_dataset_id_of(external_dashboard_id) := dataset_id if {
	dataset_id := attributes(external_dashboard_id).civitasDatasetId
	dataset_id != null
}

# released_in_core(external_dashboard_id) is true only when CORE publishes the dashboard. The
# engine's published flag can be stale while a sync is pending or failed, so readers and anonymous
# viewers need both. Undefined lookups deny (fail-secure).
released_in_core(external_dashboard_id) if {
	attributes(external_dashboard_id).released == true
}
