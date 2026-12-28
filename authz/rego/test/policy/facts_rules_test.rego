# Decisions that depend on request facts: dataset create, dataset pool move, data source
# Datapool Scope and use case install. Each case runs the full decision (main.rego) with one persona, the facts the
# gateway would send, and the stored state the AuthZ Repository returns for the dataset.

package civitas.authz.facts_rules_test

import rego.v1

import data.civitas.authz
import data.test.helpers.mock_http

ds := "11111111-1111-4111-8111-111111111111"

pool_a := "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"

pool_b := "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"

steward := ["DATASET_READ", "DATASET_UPDATE", "DATASET_CREATE", "DATAPOOL_READ", "DATAPOOL_UPDATE"]

# Edits and creates datasets in a pool, but may not manage the pool itself.
pool_editor := ["DATASET_READ", "DATASET_UPDATE", "DATASET_CREATE", "DATAPOOL_READ"]

on(perms, scope_type, scope_id) := {"perms": perms, "scope_type": scope_type, "scope_id": scope_id}

user(assignments) := mock_http.user_with_grouped_permissions(assignments)

stored(pool, status) := {"status_code": 200, "body": {"poolId": pool, "openDataAccess": false, "status": status}}

# One mock answers both repository lookups; the fixture selects the user and the stored dataset.
mock_repository(req) := {"status_code": 200, "body": data.fixture.ctx} if {
	startswith(req.url, mock_http.mock_config.authz_repository_url)
}

mock_repository(req) := data.fixture.dataset if {
	startswith(req.url, mock_http.mock_config.dataset_pool_membership_url)
}

mock_repository(req) := data.fixture.bound if {
	startswith(req.url, mock_http.mock_config.datasource_structure_version_url)
}

mock_repository(req) := object.get(data.fixture.structures, last_segment(req.url), data.fixture.structure) if {
	startswith(req.url, mock_http.mock_config.structure_version_url)
}

request(method, path, facts_header) := {
	"request": {
		"method": method,
		"path": path,
		"headers": object.union(
			{"x-userinfo": mock_http.encode_userinfo("u")},
			{"x-civitas-request-facts": facts_header | facts_header != null},
		),
	},
	"service": {"name": "portal-backend"},
}

decide(case) := result if {
	header := object.get(case, "header", mock_http.encode_facts(object.get(case, "facts", {})))
	result := authz.decision with http.send as mock_repository
		with data.fixture.ctx as case.ctx
		with data.fixture.dataset as object.get(case, "dataset", stored(pool_a, "READY"))
		with data.fixture.bound as object.get(case, "bound", {"status_code": 404, "body": {}})
		with data.fixture.structure as object.get(case, "structure", {"status_code": 404, "body": {}})
		with data.fixture.structures as object.get(case, "structures", {})
		with data.config as mock_http.mock_config
		with input as request(case.method, case.path, header)
}

move(to) := {"/datapoolId": to}

move_path := sprintf("/v1/datasets/%s/move", [ds])

denied(result) if {
	result.allow == false
	result.reason == "permission_denied"
}

# =============================================================================
# DATASET MOVE
# =============================================================================
# The old pool is the stored one: the "dataset" fixture, pool A unless a case says otherwise.

move_allow := [
	{
		"name": "steward on A and B moves A to B",
		"ctx": user([on(steward, "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"facts": move(pool_b),
	},
	{
		"name": "steward on D and B assigns pool-less D to B",
		"ctx": user([on(steward, "DATASET", ds), on(steward, "DATAPOOL", pool_b)]),
		"dataset": stored(null, "READY"),
		"facts": move(pool_b),
	},
	{
		"name": "tenant steward removes D from A",
		"ctx": user([on(steward, "TENANT", null)]),
		"facts": move(null),
	},
	{
		"name": "unscoped steward moves A to B",
		"ctx": user([on(steward, null, null)]),
		"facts": move(pool_b),
	},
	{
		"name": "tenant DATASET_CREATE plus steward on A removes D",
		"ctx": user([on(["DATASET_CREATE"], "TENANT", null), on(steward, "DATAPOOL", pool_a)]),
		"facts": move(null),
	},
	{
		"name": "steward on A keeps D in A",
		"ctx": user([on(steward, "DATAPOOL", pool_a)]),
		"facts": move(pool_a),
	},
	{
		"name": "AVAILABLE: steward on A and B with DATASET_RELEASE on A moves A to B",
		"ctx": user([on(array.concat(steward, ["DATASET_RELEASE"]), "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"dataset": stored(pool_a, "AVAILABLE"),
		"facts": move(pool_b),
	},
	{
		"name": "an upper-case target id matches a lower-case grant",
		"ctx": user([on(steward, "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"facts": move(upper(pool_b)),
	},
	{
		"name": "DRAFT: steward on A and B moves A to B",
		"ctx": user([on(steward, "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"dataset": stored(pool_a, "DRAFT"),
		"facts": move(pool_b),
	},
]

move_deny := [
	{
		"name": "steward on A removes D from A",
		"ctx": user([on(steward, "DATAPOOL", pool_a)]),
		"facts": move(null),
	},
	{
		"name": "steward on A and B removes D from A",
		"ctx": user([on(steward, "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"facts": move(null),
	},
	{
		"name": "steward on A moves D to B without a right on B",
		"ctx": user([on(steward, "DATAPOOL", pool_a)]),
		"facts": move(pool_b),
	},
	{
		"name": "steward on D removes D from A",
		"ctx": user([on(steward, "DATASET", ds)]),
		"facts": move(null),
	},
	{
		"name": "steward on D and B moves D from A to B without DATAPOOL_UPDATE on A",
		"ctx": user([on(steward, "DATASET", ds), on(steward, "DATAPOOL", pool_b)]),
		"facts": move(pool_b),
	},
	{
		"name": "steward on B pulls a foreign pool-less dataset into B",
		"ctx": user([on(steward, "DATAPOOL", pool_b)]),
		"dataset": stored(null, "READY"),
		"facts": move(pool_b),
	},
	{
		"name": "pool editor on A and B, without DATAPOOL_UPDATE on A, moves A to B",
		"ctx": user([on(pool_editor, "DATAPOOL", pool_a), on(pool_editor, "DATAPOOL", pool_b)]),
		"facts": move(pool_b),
	},
	{
		"name": "reader of D who manages A moves D from A to B",
		"ctx": user([on(["DATASET_READ", "DATAPOOL_READ", "DATAPOOL_UPDATE"], "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"facts": move(pool_b),
	},
	{
		"name": "tenant DATASET_UPDATE without DATASET_CREATE moves A to B",
		"ctx": user([on(["DATASET_READ", "DATASET_UPDATE", "DATAPOOL_UPDATE"], "TENANT", null)]),
		"facts": move(pool_b),
	},
	{
		"name": "AVAILABLE: steward on A and B without DATASET_RELEASE",
		"ctx": user([on(steward, "DATAPOOL", pool_a), on(steward, "DATAPOOL", pool_b)]),
		"dataset": stored(pool_a, "AVAILABLE"),
		"facts": move(pool_b),
	},
	{
		"name": "datapoolId absent",
		"ctx": user([on(steward, "TENANT", null)]),
		"facts": {},
	},
	{
		"name": "target is not a UUID",
		"ctx": user([on(steward, "TENANT", null)]),
		"facts": move("not-a-pool"),
	},
	{
		"name": "target is a list",
		"ctx": user([on(steward, "TENANT", null)]),
		"facts": move([pool_b]),
	},
	{
		"name": "AuthZ Repository outage on the dataset lookup",
		"ctx": user([on(steward, "TENANT", null)]),
		"dataset": {"status_code": 503, "body": {}},
		"facts": move(pool_b),
	},
	{
		"name": "unknown dataset",
		"ctx": user([on(steward, "TENANT", null)]),
		"dataset": {"status_code": 404, "body": {}},
		"facts": move(pool_b),
	},
	{
		"name": "repository without status field",
		"ctx": user([on(steward, "TENANT", null)]),
		"dataset": {"status_code": 200, "body": {"poolId": pool_a, "openDataAccess": false}},
		"facts": move(pool_b),
	},
	{
		"name": "repository without poolId field",
		"ctx": user([on(steward, "TENANT", null)]),
		"dataset": {"status_code": 200, "body": {"openDataAccess": false, "status": "READY"}},
		"facts": move(pool_b),
	},
]

test_move_allow if {
	every case in move_allow {
		result := decide(object.union(case, {"method": "POST", "path": move_path}))
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_move_deny if {
	every case in move_deny {
		result := decide(object.union(case, {"method": "POST", "path": move_path}))
		denied(result)
	}
}

# =============================================================================
# DATASET CREATE
# =============================================================================

create_allow := [
	{"name": "steward on B creates in B", "ctx": user([on(steward, "DATAPOOL", pool_b)]), "facts": {"/datapoolId": pool_b}},
	{"name": "tenant creator, explicit null", "ctx": user([on(["DATASET_CREATE"], "TENANT", null)]), "facts": {"/datapoolId": null}},
	{"name": "tenant creator, field absent", "ctx": user([on(["DATASET_CREATE"], "TENANT", null)]), "facts": {}},
	{"name": "tenant creator, any pool", "ctx": user([on(["DATASET_CREATE"], "TENANT", null)]), "facts": {"/datapoolId": pool_a}},
]

create_deny := [
	{"name": "steward on B creates in A", "ctx": user([on(steward, "DATAPOOL", pool_b)]), "facts": {"/datapoolId": pool_a}},
	{"name": "steward on B creates without a pool (null)", "ctx": user([on(steward, "DATAPOOL", pool_b)]), "facts": {"/datapoolId": null}},
	{"name": "steward on B creates without a pool (absent)", "ctx": user([on(steward, "DATAPOOL", pool_b)]), "facts": {}},
	{"name": "steward on B, pool id is not a UUID", "ctx": user([on(steward, "DATAPOOL", pool_b)]), "facts": {"/datapoolId": "pool-b"}},
	{"name": "steward on D only", "ctx": user([on(steward, "DATASET", ds)]), "facts": {"/datapoolId": pool_b}},
]

test_create_allow if {
	every case in create_allow {
		result := decide(object.union(case, {"method": "POST", "path": "/v1/datasets"}))
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_create_deny if {
	every case in create_deny {
		result := decide(object.union(case, {"method": "POST", "path": "/v1/datasets"}))
		denied(result)
	}
}

# =============================================================================
# DATA SOURCE DATAPOOL SCOPE
# =============================================================================

ds_path := "/v1/datasources/22222222-2222-4222-8222-222222222222"

source_editor := ["DATASOURCE_READ", "DATASOURCE_UPDATE", "DATASOURCE_CREATE", "DATASOURCE_RELEASE"]

datasource_allow := [
	{
		"name": "tenant editor with tenant DATAPOOL_READ names pools",
		"ctx": user([on(array.concat(source_editor, ["DATAPOOL_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": [pool_a, pool_b]},
	},
	{
		"name": "tenant editor without DATAPOOL_READ, no pools in the body",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PATCH", "path": ds_path, "facts": {},
	},
	{
		"name": "tenant editor without DATAPOOL_READ, pool list null",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": null},
	},
	{
		"name": "editor reading pool A names A",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATAPOOL_READ"], "DATAPOOL", pool_a)]),
		"method": "POST", "path": "/v1/datasources", "facts": {"/datapoolScope/datapoolIds": [pool_a]},
	},
	{
		"name": "released/meta with both permissions and a readable pool",
		"ctx": user([on(array.concat(source_editor, ["DATAPOOL_READ"]), "TENANT", null)]),
		"method": "PATCH", "path": sprintf("%s/released/meta", [ds_path]), "facts": {"/datapoolScope/datapoolIds": [pool_a]},
	},
	{
		"name": "empty pool list adds no pool",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": []},
	},
]

datasource_deny := [
	{
		"name": "tenant editor without DATAPOOL_READ names a pool",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": [pool_a]},
	},
	{
		"name": "editor reading A names A and B",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATAPOOL_READ"], "DATAPOOL", pool_a)]),
		"method": "PATCH", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": [pool_a, pool_b]},
	},
	{
		"name": "pool id is not a UUID",
		"ctx": user([on(array.concat(source_editor, ["DATAPOOL_READ"]), "TENANT", null)]),
		"method": "POST", "path": "/v1/datasources", "facts": {"/datapoolScope/datapoolIds": ["pool-a"]},
	},
	{
		"name": "pool list is a string",
		"ctx": user([on(array.concat(source_editor, ["DATAPOOL_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/datapoolScope/datapoolIds": pool_a},
	},
]

test_datasource_allow if {
	every case in datasource_allow {
		result := decide(case)
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_datasource_deny if {
	every case in datasource_deny {
		result := decide(case)
		denied(result)
	}
}

# =============================================================================
# FACTS HEADER INTEGRITY
# =============================================================================
# A tenant-wide steward may do everything; only the header decides these cases.

tenant_steward := user([on(array.concat(steward, source_editor), "TENANT", null)])

bad_headers := [
	{"name": "header missing", "header": null, "status": "missing"},
	{"name": "not base64url", "header": "%%%not-base64%%%", "status": "missing"},
	{"name": "base64 of non-JSON", "header": base64url.encode_no_pad("hello"), "status": "missing"},
	{"name": "status not_json", "header": base64url.encode_no_pad(json.marshal({"v": 1, "status": "not_json", "facts": {}})), "status": "not_json"},
	{"name": "status too_large", "header": base64url.encode_no_pad(json.marshal({"v": 1, "status": "too_large", "facts": {}})), "status": "too_large"},
	{"name": "unknown version", "header": base64url.encode_no_pad(json.marshal({"v": 2, "status": "ok", "facts": {}})), "status": "ok"},
	{"name": "facts not an object", "header": base64url.encode_no_pad(json.marshal({"v": 1, "status": "ok", "facts": []})), "status": "ok"},
]

endpoints_with_facts := [
	{"method": "POST", "path": "/v1/datasets"},
	{"method": "POST", "path": move_path},
	{"method": "POST", "path": "/v1/datasources"},
	{"method": "PUT", "path": ds_path},
	{"method": "PATCH", "path": ds_path},
	{"method": "PATCH", "path": sprintf("%s/released/meta", [ds_path])},
]

decide_header(endpoint, header) := result if {
	userinfo := {"x-userinfo": mock_http.encode_userinfo("u")}
	facts := {"x-civitas-request-facts": header | header != null}
	result := authz.decision with http.send as mock_repository
		with data.fixture.ctx as tenant_steward
		with data.fixture.dataset as stored(null, "READY")
		with data.config as mock_http.mock_config
		with input as {
			"request": {"method": endpoint.method, "path": endpoint.path, "headers": object.union(userinfo, facts)},
			"service": {"name": "portal-backend"},
		}
}

test_bad_facts_header_denies_every_facts_endpoint if {
	every endpoint in endpoints_with_facts {
		every bad in bad_headers {
			result := decide_header(endpoint, bad.header)
			denied(result)
			result.facts_status == bad.status
		}
	}
}

# Endpoints without a facts rule ignore the header entirely.
test_endpoint_without_rule_ignores_bad_header if {
	every bad in bad_headers {
		result := decide_header({"method": "PATCH", "path": sprintf("/v1/datasets/%s", [ds])}, bad.header)
		result.allow == true
	}
}

# A rule named in data.json but not implemented denies instead of being skipped.
test_unknown_rule_name_denies if {
	endpoints := {"/v1/datasets": {"_collection": true, "POST": "DATASET_CREATE", "_facts_rules": {"POST": "no_such_rule"}}}
	result := decide_header({"method": "POST", "path": "/v1/datasets"}, mock_http.encode_facts({}))
		with data.backends.portal_backend.endpoints as endpoints
	denied(result)
}

# A granted decision carries no facts diagnosis.
test_granted_decision_has_no_facts_status if {
	result := decide({
		"ctx": user([on(steward, "TENANT", null)]),
		"method": "POST", "path": "/v1/datasets", "facts": {},
	})
	result.allow == true
	not result.facts_status
}

# =============================================================================
# DATA SOURCE DATA STRUCTURE VERSION
# =============================================================================

version_a := "dddddddd-dddd-4ddd-8ddd-dddddddddddd"

version_b := "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee"

structure_x := "ffffffff-ffff-4fff-8fff-ffffffffffff"

bound(version) := {"status_code": 200, "body": {"dataStructureVersionId": version}}

structure(id) := {"status_code": 200, "body": {"dataStructureId": id}}

structure_allow := [
	{
		"name": "editor reading the structure binds a new version",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": version_b},
		"bound": bound(version_a), "structure": structure(structure_x),
	},
	{
		"name": "structure-scoped reader binds a version of that structure",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_x)]),
		"method": "POST", "path": "/v1/datasources", "facts": {"/dataStructureVersionId": version_b},
		"structure": structure(structure_x),
	},
	{
		"name": "editor without structure read keeps the bound version",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": version_a},
		"bound": bound(version_a),
	},
	{
		"name": "upper-case id of the bound version counts as unchanged",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PATCH", "path": ds_path, "facts": {"/dataStructureVersionId": upper(version_a)},
		"bound": bound(version_a),
	},
	{
		"name": "no version in the body adds no condition",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PATCH", "path": ds_path, "facts": {},
	},
	{
		"name": "null version unbinds without a check",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": null},
		"bound": bound(version_a),
	},
]

structure_deny := [
	{
		"name": "tenant-wide editor without structure read binds a new version",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": version_b},
		"bound": bound(version_a), "structure": structure(structure_x),
	},
	{
		"name": "create with a version the caller may not read",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "POST", "path": "/v1/datasources", "facts": {"/dataStructureVersionId": version_b},
		"structure": structure(structure_x),
	},
	{
		"name": "reader of another structure",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", ds)]),
		"method": "PATCH", "path": ds_path, "facts": {"/dataStructureVersionId": version_b},
		"bound": bound(version_a), "structure": structure(structure_x),
	},
	{
		"name": "unknown version",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": version_b},
		"bound": bound(version_a),
	},
	{
		"name": "version that is not a UUID",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {"/dataStructureVersionId": "v1"},
	},
	{
		"name": "a readable version does not excuse an unreadable pool",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path,
		"facts": {"/dataStructureVersionId": version_b, "/datapoolScope/datapoolIds": [pool_a]},
		"bound": bound(version_a), "structure": structure(structure_x),
	},
]

test_datasource_structure_allow if {
	every case in structure_allow {
		result := decide(case)
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_datasource_structure_deny if {
	every case in structure_deny {
		result := decide(case)
		denied(result)
	}
}

# =============================================================================
# DATA SOURCE API CALL DATA STRUCTURES
# =============================================================================

last_segment(url) := segment if {
	segments := split(url, "/")
	segment := segments[count(segments) - 1]
}

api_calls := "/connector/apiCalls/*/dataStructureVersionId"

structure_y := "33333333-3333-4333-8333-333333333333"

api_call_allow := [
	{
		"name": "structure reader binds versions to API calls",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "POST", "path": "/v1/datasources", "facts": {api_calls: [version_a, version_b]},
		"structure": structure(structure_x),
	},
	{
		"name": "reader of both structures binds a version of each",
		"ctx": user([
			on(source_editor, "TENANT", null),
			on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_x),
			on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_y),
		]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: [version_a, version_b]},
		"structures": {version_a: structure(structure_x), version_b: structure(structure_y)},
	},
	{
		"name": "API calls without versions add no condition",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: []},
	},
	{
		"name": "a PATCH without API calls adds no condition",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PATCH", "path": ds_path, "facts": {"/dataStructureVersionId": null},
	},
]

api_call_deny := [
	{
		"name": "tenant-wide editor without structure read binds a version to an API call",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "POST", "path": "/v1/datasources", "facts": {api_calls: [version_b]},
		"structure": structure(structure_x),
	},
	{
		"name": "editor without structure read saves an API call with its stored version",
		"ctx": user([on(source_editor, "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: [version_a]},
		"structure": structure(structure_x),
	},
	{
		"name": "reader of one structure binds a version of another",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_x)]),
		"method": "PATCH", "path": ds_path, "facts": {api_calls: [version_a, version_b]},
		"structures": {version_a: structure(structure_x), version_b: structure(structure_y)},
	},
	{
		"name": "unknown version of an API call",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: [version_b]},
	},
	{
		"name": "version of an API call that is not a UUID",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: ["v1"]},
	},
	{
		"name": "API call versions that are not a list",
		"ctx": user([on(array.concat(source_editor, ["DATASTRUCTURE_READ"]), "TENANT", null)]),
		"method": "PUT", "path": ds_path, "facts": {api_calls: version_b},
		"structure": structure(structure_x),
	},
	{
		"name": "a readable API call version does not excuse an unreadable default version",
		"ctx": user([on(source_editor, "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_x)]),
		"method": "PUT", "path": ds_path,
		"facts": {"/dataStructureVersionId": version_b, api_calls: [version_a]},
		"structures": {version_a: structure(structure_x), version_b: structure(structure_y)},
	},
]

test_datasource_api_call_structures_allow if {
	every case in api_call_allow {
		result := decide(case)
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_datasource_api_call_structures_deny if {
	every case in api_call_deny {
		result := decide(case)
		denied(result)
	}
}

# =============================================================================
# DATA STRUCTURE FROM A VERSION
# =============================================================================

from_version_path := sprintf("/v1/datastructures/%s/versions/%s/duplicate-as-datastructure", [structure_x, version_a])

structure_steward := ["DATASTRUCTURE_READ", "DATASTRUCTURE_CREATE", "DATASTRUCTURE_UPDATE"]

from_version_allow := [
	{"name": "tenant steward", "ctx": user([on(structure_steward, "TENANT", null)])},
	{"name": "unscoped steward", "ctx": user([on(structure_steward, null, null)])},
	{
		"name": "tenant creator reading the source",
		"ctx": user([on(["DATASTRUCTURE_CREATE"], "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_x)]),
	},
]

from_version_deny := [
	{"name": "steward on the source only", "ctx": user([on(structure_steward, "DATASTRUCTURE", structure_x)])},
	{"name": "tenant creator without read on the source", "ctx": user([on(["DATASTRUCTURE_CREATE"], "TENANT", null), on(["DATASTRUCTURE_READ"], "DATASTRUCTURE", structure_y)])},
	{"name": "tenant reader without create", "ctx": user([on(["DATASTRUCTURE_READ"], "TENANT", null)])},
]

test_datastructure_from_version_allow if {
	every case in from_version_allow {
		result := decide(object.union(case, {"method": "POST", "path": from_version_path}))
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_datastructure_from_version_deny if {
	every case in from_version_deny {
		result := decide(object.union(case, {"method": "POST", "path": from_version_path}))
		denied(result)
	}
}

test_datastructure_from_version_ignores_bad_header if {
	every bad in bad_headers {
		result := decide({"ctx": user([on(structure_steward, "TENANT", null)]), "header": bad.header, "method": "POST", "path": from_version_path})
		result.allow == true
	}
}

# =============================================================================
# USE CASE INSTALL
# =============================================================================

# The route permissions of POST /v1/use-cases. A use case has no scope, so only a tenant-wide grant
# gives them (endpoint_coverage_test). The rule adds DATAPOOL_READ on the body's pool.
installer := ["USECASE_CREATE", "DATASTRUCTURE_CREATE", "DATASTRUCTURE_UPDATE", "DATASOURCE_CREATE", "DATASET_CREATE", "DATASET_UPDATE"]

tenant_installer := user([on(array.concat(installer, ["DATAPOOL_READ"]), "TENANT", null)])

installer_without_pool_read := user([on(installer, "TENANT", null)])

installer_reading_b := user([on(installer, "TENANT", null), on(["DATAPOOL_READ"], "DATAPOOL", pool_b)])

install_allow := [
	{"name": "installer reading B installs into B", "ctx": installer_reading_b, "facts": {"/datapoolId": pool_b}},
	{"name": "tenant installer installs into any pool", "ctx": tenant_installer, "facts": {"/datapoolId": pool_a}},
	{"name": "installer without DATAPOOL_READ, explicit null", "ctx": installer_without_pool_read, "facts": {"/datapoolId": null}},
	{"name": "installer without DATAPOOL_READ, field absent", "ctx": installer_without_pool_read, "facts": {}},
]

install_deny := [
	{"name": "installer reading B installs into A", "ctx": installer_reading_b, "facts": {"/datapoolId": pool_a}},
	{"name": "installer without DATAPOOL_READ installs into a pool", "ctx": installer_without_pool_read, "facts": {"/datapoolId": pool_a}},
	{"name": "pool id is not a UUID", "ctx": tenant_installer, "facts": {"/datapoolId": "pool-a"}},
	{"name": "body names a version in an API call", "ctx": tenant_installer, "facts": {"/datapoolId": pool_a, api_calls: [version_a]}},
	{"name": "body without a pool names a version", "ctx": tenant_installer, "facts": {"/dataStructureVersionId": version_a}},
	{"name": "body names a Datapool Scope", "ctx": tenant_installer, "facts": {"/datapoolId": pool_a, "/datapoolScope/datapoolIds": [pool_b]}},
]

test_use_case_install_allow if {
	every case in install_allow {
		result := decide(object.union(case, {"method": "POST", "path": "/v1/use-cases"}))
		result.allow == true
		result.reason == "permission_granted"
	}
}

test_use_case_install_deny if {
	every case in install_deny {
		result := decide(object.union(case, {"method": "POST", "path": "/v1/use-cases"}))
		denied(result)
	}
}

test_use_case_install_bad_header_denies if {
	every bad in bad_headers {
		result := decide({"ctx": tenant_installer, "header": bad.header, "method": "POST", "path": "/v1/use-cases"})
		denied(result)
	}
}
