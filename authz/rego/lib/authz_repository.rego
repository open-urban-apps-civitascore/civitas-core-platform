# CIVITAS CORE AuthZ - AuthZ Repository Lookups
# GET {base_url}/{id} against the AuthZ Repository, with the shared timeout and optional
# cross-evaluation caching from data.config.
#
# raise_error=false: a failed lookup yields undefined, so every caller fails secure.

package civitas.authz.lib.authz_repository

import rego.v1

default request_timeout := "5s"

request_timeout := data.config.authz_request_timeout if {
	data.config.authz_request_timeout
}

# Cache duration for responses (seconds). Default 0 = disabled.
default cache_duration_seconds := 0

cache_duration_seconds := data.config.authz_cache_duration_seconds if {
	data.config.authz_cache_duration_seconds
}

# lookup(base_url, id) → the response body. Undefined when no URL is configured, the id is empty,
# or the lookup failed or did not answer 200.

# Uncached path (default): fresh lookup every evaluation.
lookup(base_url, id) := body if {
	cache_duration_seconds == 0
	base_url
	id != ""
	response := http.send({
		"method": "GET",
		"url": concat("", [base_url, "/", id]),
		"timeout": request_timeout,
		"headers": {"Accept": "application/json"},
		"raise_error": false,
	})
	response.status_code == 200
	body := response.body
}

# Cached path: reuse the response across evaluations for cache_duration_seconds.
lookup(base_url, id) := body if {
	cache_duration_seconds > 0
	base_url
	id != ""
	response := http.send({
		"method": "GET",
		"url": concat("", [base_url, "/", id]),
		"timeout": request_timeout,
		"headers": {"Accept": "application/json"},
		"raise_error": false,
		"force_cache": true,
		"force_cache_duration_seconds": cache_duration_seconds,
	})
	response.status_code == 200
	body := response.body
}
