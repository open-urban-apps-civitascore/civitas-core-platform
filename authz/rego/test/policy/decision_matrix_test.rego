# Parametrized decision matrix for the portal-backend scope model.
#
# Table-driven coverage of the allow/deny decision AND the emitted scope header across
# all data-entity resource types. Complements the behaviour-specific tests in
# main_test.rego / main_security_test.rego (which stay as named tests for readable
# failures); this matrix asserts the full tuple (allow + reason + X-Allowed-Scope-Ids)
# uniformly so a regression in header computation for any resource type is caught.
#
# The per-case user context is injected via `with data.fixture.ctx` and returned by a
# single mock (Rego cannot select a mock function from a table row).

package civitas.authz.decision_matrix_test

import rego.v1

import data.civitas.authz
import data.test.helpers.mock_http

mock_ctx(_) := {"status_code": 200, "body": data.fixture.ctx}

request(method, path) := {
	"request": {"method": method, "path": path, "headers": {"x-userinfo": mock_http.encode_userinfo("u")}},
	"service": {"name": "portal-backend"},
}

# Every case also carries the facts header; `facts` defaults to an empty body.
request_with_facts(case) := object.union(request(case.method, case.path), {"request": {"headers": {
	"x-userinfo": mock_http.encode_userinfo("u"),
	"x-civitas-request-facts": mock_http.encode_facts(object.get(case, "facts", {})),
}}})

# --- ALLOW cases: {name, ctx, method, path, scope} — scope = expected X-Allowed-Scope-Ids ---
allow_cases := [
	# Resource endpoint reached by the matching specific scope → header carries that id.
	{
		"name": "dataset resource, matching DATASET scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasets/dataset-1", "scope": "dataset-1",
	},
	# Dashboard changes need the dashboard right of the dataset, the same right the dashboard service checks.
	{
		"name": "dataset visualization create, DATASET_DASHBOARD_UPDATE on the dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "dataset-1"),
		"method": "POST", "path": "/v1/datasets/dataset-1/visualizations", "scope": "dataset-1",
	},
	{
		"name": "dataset visualization replace, DATASET_DASHBOARD_UPDATE on the dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "dataset-1"),
		"method": "PUT", "path": "/v1/datasets/dataset-1/visualizations/viz-1", "scope": "dataset-1",
	},
	{
		"name": "dataset visualization delete, DATASET_DASHBOARD_UPDATE on the dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "dataset-1"),
		"method": "DELETE", "path": "/v1/datasets/dataset-1/visualizations/viz-1", "scope": "dataset-1",
	},
	# Reading dashboards needs the dashboard read right, not the dataset read right.
	{
		"name": "dataset visualization list, DATASET_DASHBOARD_READ on the dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasets/dataset-1/visualizations", "scope": "dataset-1",
	},
	{
		"name": "dataset visualization detail, DATASET_DASHBOARD_READ on the dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasets/dataset-1/visualizations/viz-1", "scope": "dataset-1",
	},
	{
		"name": "datasource resource, matching DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "ds-1"),
		"method": "GET", "path": "/v1/datasources/ds-1", "scope": "ds-1",
	},
	{
		"name": "datastructure resource, matching DATASTRUCTURE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASTRUCTURE_READ"], "DATASTRUCTURE", "dst-1"),
		"method": "GET", "path": "/v1/datastructures/dst-1", "scope": "dst-1",
	},
	{
		"name": "datapool resource, matching DATAPOOL scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATAPOOL_READ"], "DATAPOOL", "pool-1"),
		"method": "GET", "path": "/v1/datapools/pool-1", "scope": "pool-1",
	},
	# Collection endpoint with a TENANT grant → wildcard.
	{
		"name": "dataset collection, TENANT scope",
		"ctx": mock_http.user_with_permissions(["DATASET_READ"]),
		"method": "GET", "path": "/v1/datasets", "scope": "*",
	},
	{
		"name": "user collection, TENANT scope",
		"ctx": mock_http.user_with_permissions(["USER_READ"]),
		"method": "GET", "path": "/v1/users", "scope": "*",
	},
	# Collection endpoint with a specific scope → that id in the header.
	{
		"name": "datasource collection, specific DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "ds-1"),
		"method": "GET", "path": "/v1/datasources", "scope": "ds-1",
	},
	# Resource endpoint on a TENANT resource with a TENANT grant → wildcard.
	{
		"name": "user resource, TENANT scope",
		"ctx": mock_http.user_with_permissions(["USER_READ"]),
		"method": "GET", "path": "/v1/users/u-1", "scope": "*",
	},
	# Unscoped (scopeType=null) grant is tenant-wide → wildcard.
	{
		"name": "dataset collection, unscoped grant",
		"ctx": mock_http.user_with_unscoped_permissions(["DATASET_READ"]),
		"method": "GET", "path": "/v1/datasets", "scope": "*",
	},
	{
		"name": "dataset collection create, DATAPOOL scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_CREATE"], "DATAPOOL", "7f3c9a1e-0000-4000-8000-000000000001"),
		"method": "POST", "path": "/v1/datasets", "scope": "", "pool": "7f3c9a1e-0000-4000-8000-000000000001",
		"facts": {"/datapoolId": "7f3c9a1e-0000-4000-8000-000000000001"},
	},
	# Connection test: a reader may test. Unsaved values need a tenant-wide grant, a saved Data
	# source a grant on it.
	{
		"name": "datasource connection test, TENANT scope",
		"ctx": mock_http.user_with_permissions(["DATASOURCE_READ"]),
		"method": "POST", "path": "/v1/datasources/connection-test", "scope": "*",
	},
	{
		"name": "saved datasource connection test, matching DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "ds-1"),
		"method": "POST", "path": "/v1/datasources/ds-1/connection-test", "scope": "ds-1",
	},
]

test_matrix_allow if {
	every case in allow_cases {
		result := authz.decision with http.send as mock_ctx
			with data.fixture.ctx as case.ctx
			with data.config as mock_http.mock_config
			with input as request_with_facts(case)
		result.allow == true
		result.reason == "permission_granted"
		result.headers["X-Allowed-Scope-Ids"] == case.scope
		object.get(result.headers, "X-Allowed-Pool-Ids", "") == object.get(case, "pool", "")
	}
}

# --- DENY cases: {name, ctx, method, path} → permission_denied, no scope header ---
deny_cases := [
	# A dashboard reader may not change dashboards.
	{
		"name": "dataset visualization create, only DATASET_DASHBOARD_READ",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "dataset-1"),
		"method": "POST", "path": "/v1/datasets/dataset-1/visualizations",
	},
	{
		"name": "dataset visualization replace, only DATASET_DASHBOARD_READ",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "dataset-1"),
		"method": "PUT", "path": "/v1/datasets/dataset-1/visualizations/viz-1",
	},
	{
		"name": "dataset visualization delete, only DATASET_DASHBOARD_READ",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "dataset-1"),
		"method": "DELETE", "path": "/v1/datasets/dataset-1/visualizations/viz-1",
	},
	{
		"name": "dataset resource, wrong DATASET scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "dataset-2"),
		"method": "GET", "path": "/v1/datasets/dataset-1",
	},
	{
		"name": "dataset visualization replace, DATASET_UPDATE without the dashboard right",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_UPDATE"], "DATASET", "dataset-1"),
		"method": "PUT", "path": "/v1/datasets/dataset-1/visualizations/viz-1",
	},
	{
		"name": "dataset visualization detail, DATASET_READ without the dashboard right",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasets/dataset-1/visualizations/viz-1",
	},
	{
		"name": "dataset visualization list, DATASET_READ without the dashboard right",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasets/dataset-1/visualizations",
	},
	{
		"name": "dataset visualization create, DATASET_DASHBOARD_UPDATE on another dataset",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "dataset-2"),
		"method": "POST", "path": "/v1/datasets/dataset-1/visualizations",
	},
	{
		"name": "datasource resource, wrong DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "other"),
		"method": "GET", "path": "/v1/datasources/ds-1",
	},
	{
		"name": "datastructure resource, wrong DATASTRUCTURE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASTRUCTURE_READ"], "DATASTRUCTURE", "other"),
		"method": "GET", "path": "/v1/datastructures/dst-1",
	},
	{
		"name": "datapool resource, wrong DATAPOOL scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATAPOOL_READ"], "DATAPOOL", "other"),
		"method": "GET", "path": "/v1/datapools/pool-1",
	},
	{
		"name": "dataset collection, unrelated permission",
		"ctx": mock_http.user_with_permissions(["USER_READ"]),
		"method": "GET", "path": "/v1/datasets",
	},
	{
		# Q-006 fail-secure: DATASET scope does not satisfy a DATASOURCE collection.
		"name": "datasource collection, scope-type mismatch",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASET", "dataset-1"),
		"method": "GET", "path": "/v1/datasources",
	},
	{
		"name": "dataset collection create, DATASET scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASET_CREATE"], "DATASET", "dataset-1"),
		"method": "POST", "path": "/v1/datasets",
	},
	{
		"name": "datasource collection create, DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_CREATE"], "DATASOURCE", "ds-1"),
		"method": "POST", "path": "/v1/datasources",
	},
	{
		"name": "datasource connection test, TENANT scope without DATASOURCE_READ",
		"ctx": mock_http.user_with_permissions(["DATASOURCE_CREATE", "DATASOURCE_UPDATE"]),
		"method": "POST", "path": "/v1/datasources/connection-test",
	},
	{
		"name": "datasource connection test, DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "ds-1"),
		"method": "POST", "path": "/v1/datasources/connection-test",
	},
	{
		"name": "saved datasource connection test, update permission only",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_UPDATE"], "DATASOURCE", "ds-1"),
		"method": "POST", "path": "/v1/datasources/ds-1/connection-test",
	},
	{
		"name": "saved datasource connection test, wrong DATASOURCE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASOURCE_READ"], "DATASOURCE", "other"),
		"method": "POST", "path": "/v1/datasources/ds-1/connection-test",
	},
	{
		"name": "datastructure collection create, DATASTRUCTURE scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATASTRUCTURE_CREATE"], "DATASTRUCTURE", "dst-1"),
		"method": "POST", "path": "/v1/datastructures",
	},
	{
		"name": "datapool collection create, DATAPOOL scope",
		"ctx": mock_http.user_with_scoped_permissions(["DATAPOOL_CREATE"], "DATAPOOL", "pool-1"),
		"method": "POST", "path": "/v1/datapools",
	},
]

test_matrix_deny if {
	every case in deny_cases {
		result := authz.decision with http.send as mock_ctx
			with data.fixture.ctx as case.ctx
			with data.config as mock_http.mock_config
			with input as request_with_facts(case)
		result.allow == false
		result.reason == "permission_denied"
		not result.headers
	}
}
