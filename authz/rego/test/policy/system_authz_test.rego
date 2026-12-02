# Tests for the OPA API authorization policy

package system.authz_test

import rego.v1

import data.system.authz

req(method, path, params) := {"method": method, "path": path, "params": params, "headers": {}, "identity": ""}

decision_path := ["v1", "data", "civitas", "authz", "decision"]

# Allowed

test_allows_decision_query if {
	authz.allow with input as req("POST", decision_path, {})
}

test_allows_ngsild_decision_query if {
	authz.allow with input as req("POST", ["v1", "data", "civitas", "ngsild", "decision"], {})
}

test_allows_trino_allow_query if {
	authz.allow with input as req("POST", ["v1", "data", "civitas", "trino", "allow"], {})
}

test_allows_trino_row_filters_query if {
	authz.allow with input as req("POST", ["v1", "data", "civitas", "trino", "row_filters", "result"], {})
}

test_allows_superset_rule_query if {
	authz.allow with input as req("POST", ["v1", "data", "civitas", "superset", "can_read_core_dashboard"], {})
}

test_denies_superset_package_query if {
	not authz.allow with input as req("POST", ["v1", "data", "civitas", "superset"], {})
}

test_denies_trino_internal_rule_query if {
	not authz.allow with input as req("POST", ["v1", "data", "civitas", "trino", "user_context"], {})
}

test_denies_put_on_trino_allow if {
	not authz.allow with input as req("PUT", ["v1", "data", "civitas", "trino", "allow"], {})
}

test_allows_health if {
	authz.allow with input as req("GET", ["health"], {})
}

test_allows_health_probe_params if {
	authz.allow with input as req("GET", ["health"], {"plugins": [""], "bundle": ["true"]})
}

test_allows_health_bundles_param if {
	authz.allow with input as req("GET", ["health"], {"bundles": [""]})
}

# Policy writes

test_denies_policy_put if {
	not authz.allow with input as req("PUT", ["v1", "policies", "policies", "apisix", "main.rego"], {})
}

test_denies_policy_delete if {
	not authz.allow with input as req("DELETE", ["v1", "policies", "policies", "apisix", "main.rego"], {})
}

# Data writes, also on the decision document itself

test_denies_data_put if {
	not authz.allow with input as req("PUT", ["v1", "data", "backends"], {})
}

test_denies_data_patch if {
	not authz.allow with input as req("PATCH", ["v1", "data", "config"], {})
}

test_denies_data_delete if {
	not authz.allow with input as req("DELETE", ["v1", "data"], {})
}

test_denies_put_on_decision_path if {
	not authz.allow with input as req("PUT", decision_path, {})
}

test_denies_patch_on_decision_path if {
	not authz.allow with input as req("PATCH", decision_path, {})
}

test_denies_delete_on_decision_path if {
	not authz.allow with input as req("DELETE", decision_path, {})
}

# Reads beyond the decision query

test_denies_policy_list if {
	not authz.allow with input as req("GET", ["v1", "policies"], {})
}

test_denies_data_get if {
	not authz.allow with input as req("GET", decision_path, {})
}

test_denies_other_data_query if {
	not authz.allow with input as req("POST", ["v1", "data", "backends"], {})
}

test_denies_parent_of_decision if {
	not authz.allow with input as req("POST", ["v1", "data", "civitas", "authz"], {})
}

test_denies_child_of_decision if {
	not authz.allow with input as req("POST", array.concat(decision_path, ["allow"]), {})
}

test_denies_system_authz_query if {
	not authz.allow with input as req("POST", ["v1", "data", "system", "authz", "allow"], {})
}

test_denies_v0_data if {
	not authz.allow with input as req("POST", ["v0", "data", "civitas", "authz", "decision"], {})
}

test_denies_ad_hoc_query if {
	not authz.allow with input as req("POST", ["v1", "query"], {})
}

test_denies_root_query if {
	not authz.allow with input as req("POST", [""], {})
}

test_denies_config if {
	not authz.allow with input as req("GET", ["v1", "config"], {})
}

test_denies_status if {
	not authz.allow with input as req("GET", ["v1", "status"], {})
}

test_denies_metrics if {
	not authz.allow with input as req("GET", ["metrics"], {})
}

test_denies_compile if {
	not authz.allow with input as req("POST", ["v1", "compile"], {})
}

# Query parameters on the decision query

test_denies_decision_with_explain if {
	not authz.allow with input as req("POST", decision_path, {"explain": ["full"]})
}

test_denies_decision_with_instrument if {
	not authz.allow with input as req("POST", decision_path, {"instrument": ["true"]})
}

test_denies_decision_with_metrics if {
	not authz.allow with input as req("POST", decision_path, {"metrics": [""]})
}

# Health check

test_denies_health_post if {
	not authz.allow with input as req("POST", ["health"], {})
}

test_denies_health_subpath if {
	not authz.allow with input as req("GET", ["health", "live"], {})
}
