# Endpoint scope-coverage tests for portal-backend sub-resources.
#
# Covers the nested dataset sub-resources (datasinks, layers, styles, pipelines, mappings)
# with the same allow / wrong-scope-deny / unauthenticated-deny checks the top-level
# resources get, and the AND-permission group-assignments endpoint. These are gated
# by DATASET_READ / DATASET_UPDATE on the parent dataset (the {id} is the scopeId).

package civitas.authz.endpoint_coverage_test

import rego.v1

import data.civitas.authz
import data.test.helpers.mock_http

portal_request(method, path) := {
	"request": {
		"method": method,
		"path": path,
		"headers": {"x-userinfo": mock_http.encode_userinfo("test-user")},
	},
	"service": {"name": "portal-backend"},
}

portal_request_no_auth(method, path) := {
	"request": {"method": method, "path": path, "headers": {}},
	"service": {"name": "portal-backend"},
}

mock_send_dataset_abc_reader(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "dataset-abc")}
mock_send_dataset_abc_editor(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_UPDATE"], "DATASET", "dataset-abc")}
mock_send_dataset_other_reader(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_READ"], "DATASET", "other-dataset")}

# GET sub-resource paths under /datasets/{id}, all gated by DATASET_READ on the dataset.
dataset_read_subresource_paths := {
	"/v1/datasets/dataset-abc/datasinks",
	"/v1/datasets/dataset-abc/datasinks/sink-1",
	"/v1/datasets/dataset-abc/layers",
	"/v1/datasets/dataset-abc/layers/layer-1",
	"/v1/datasets/dataset-abc/styles",
	"/v1/datasets/dataset-abc/styles/style-1",
	"/v1/datasets/dataset-abc/pipelines",
	"/v1/datasets/dataset-abc/pipelines/pipe-1",
	"/v1/datasets/dataset-abc/mappings",
	"/v1/datasets/dataset-abc/mappings/mapping-1",
}

# The matching DATASET scope grants read and carries the dataset id as the scope header.
test_dataset_subresources_allowed_with_dataset_scope if {
	every path in dataset_read_subresource_paths {
		result := authz.decision with http.send as mock_send_dataset_abc_reader
			with data.config as mock_http.mock_config
			with input as portal_request("GET", path)
		result.allow == true
		result.reason == "permission_granted"
		result.headers["X-Allowed-Scope-Ids"] == "dataset-abc"
	}
}

# A DATASET scope for a different dataset must not grant access to these sub-resources.
test_dataset_subresources_denied_wrong_scope if {
	every path in dataset_read_subresource_paths {
		result := authz.decision with http.send as mock_send_dataset_other_reader
			with data.config as mock_http.mock_config
			with input as portal_request("GET", path)
		result.allow == false
		result.reason == "permission_denied"
	}
}

# Unauthenticated requests to the sub-resources are denied.
test_dataset_subresources_denied_unauthenticated if {
	every path in dataset_read_subresource_paths {
		result := authz.decision with input as portal_request_no_auth("GET", path)
		result.allow == false
	}
}

# Writing a sub-resource requires DATASET_UPDATE, not merely DATASET_READ.
test_dataset_subresource_write_requires_update if {
	result := authz.decision with http.send as mock_send_dataset_abc_reader
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datasets/dataset-abc/datasinks")
	result.allow == false
	result.reason == "permission_denied"
}

test_dataset_subresource_write_allowed_with_update if {
	result := authz.decision with http.send as mock_send_dataset_abc_editor
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datasets/dataset-abc/datasinks")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {"DATASET_UPDATE"}
}

# Replacing the configuration of a Data storage (its tables or entity types) and deleting it
# require DATASET_UPDATE; DATASET_READ is not enough.
data_sink_write_requests := {
	"PUT": "/v1/datasets/dataset-abc/datasinks/sink-1",
	"DELETE": "/v1/datasets/dataset-abc/datasinks/sink-1",
}

test_data_sink_replace_and_delete_allowed_with_update if {
	every method, path in data_sink_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_editor
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == true
		result.required_permissions == {"DATASET_UPDATE"}
	}
}

test_data_sink_replace_and_delete_denied_with_read if {
	every method, path in data_sink_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_reader
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == false
		result.reason == "permission_denied"
	}
}

mock_send_dataset_abc_creator_deleter(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_READ", "DATASET_CREATE", "DATASET_DELETE"], "DATASET", "dataset-abc")}

pipeline_write_requests := {
	"POST": "/v1/datasets/dataset-abc/pipelines",
	"DELETE": "/v1/datasets/dataset-abc/pipelines/pipe-1",
}

test_pipeline_create_and_delete_allowed_with_update if {
	every method, path in pipeline_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_editor
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == true
		result.required_permissions == {"DATASET_UPDATE"}
	}
}

test_pipeline_create_and_delete_denied_without_update if {
	every method, path in pipeline_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_creator_deleter
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == false
		result.reason == "permission_denied"
	}
}

# =============================================================================
# GROUP-ASSIGNMENTS AND-PERMISSION ENDPOINT
# =============================================================================
# PUT /v1/groups/{id}/assignments requires BOTH ASSIGNMENT_CREATE and
# ASSIGNMENT_DELETE (a tenant-scoped resource).

mock_send_assignment_both(_) := {"status_code": 200, "body": mock_http.user_with_permissions(["ASSIGNMENT_CREATE", "ASSIGNMENT_DELETE"])}
mock_send_assignment_create_only(_) := {"status_code": 200, "body": mock_http.user_with_permissions(["ASSIGNMENT_CREATE"])}

test_group_assignments_and_permission_allowed if {
	result := authz.decision with http.send as mock_send_assignment_both
		with data.config as mock_http.mock_config
		with input as portal_request("PUT", "/v1/groups/group-1/assignments")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {"ASSIGNMENT_CREATE", "ASSIGNMENT_DELETE"}
}

test_group_assignments_and_permission_partial_denied if {
	result := authz.decision with http.send as mock_send_assignment_create_only
		with data.config as mock_http.mock_config
		with input as portal_request("PUT", "/v1/groups/group-1/assignments")
	result.allow == false
	result.reason == "permission_denied"
}

# The next two tests are a pair: the same DATASET_UPDATE-only caller must pass on
# /ready/meta and fail on /released/meta. Either test alone still passes if the
# /ready/meta mapping silently gains DATASET_RELEASE.

test_ready_meta_allowed_with_update_alone if {
	result := authz.decision with http.send as mock_send_dataset_abc_editor
		with data.config as mock_http.mock_config
		with input as portal_request("PATCH", "/v1/datasets/dataset-abc/ready/meta")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {"DATASET_UPDATE"}
	result.headers["X-Allowed-Scope-Ids"] == "dataset-abc"
}

test_released_meta_denied_with_update_alone if {
	result := authz.decision with http.send as mock_send_dataset_abc_editor
		with data.config as mock_http.mock_config
		with input as portal_request("PATCH", "/v1/datasets/dataset-abc/released/meta")
	result.allow == false
	result.reason == "permission_denied"
}

test_ready_meta_denied_with_read_only if {
	result := authz.decision with http.send as mock_send_dataset_abc_reader
		with data.config as mock_http.mock_config
		with input as portal_request("PATCH", "/v1/datasets/dataset-abc/ready/meta")
	result.allow == false
	result.reason == "permission_denied"
}

test_ready_meta_denied_unauthenticated if {
	result := authz.decision with input as portal_request_no_auth("PATCH", "/v1/datasets/dataset-abc/ready/meta")
	result.allow == false
}

# =============================================================================
# NGSI-LD NAMED API (frost-server service, route label NGSI_LD)
# =============================================================================
# Each NGSI-LD pattern needs the permission of the contract table on the dataset.

ngsi_ld_request(method, rest) := {
	"request": {
		"method": method,
		"path": concat("/", ["/v1/datasets/dataset-abc/weather/ngsi-ld/v1", rest]),
		"headers": {
			"x-userinfo": mock_http.encode_userinfo("test-user"),
			"host": "api.localhost",
		},
	},
	"service": {"name": "frost-server"},
	"route": {"labels": {
		"civitas-named-api-standard": "NGSI_LD",
		"civitas-ngsild-writes-enabled": "true",
		"civitas-ngsild-subscriptions-enabled": "true",
	}},
}

# method, <rest>, required permissions
ngsi_ld_permission_matrix := [
	["GET", "entities", {"DATASET_PAYLOAD_READ"}],
	["GET", "types/WeatherObserved", {"DATASET_PAYLOAD_READ"}],
	["POST", "entities", {"DATASET_PAYLOAD_CREATE"}],
	["PATCH", "entities/e1", {"DATASET_PAYLOAD_UPDATE"}],
	["PUT", "entities/e1", {"DATASET_PAYLOAD_UPDATE"}],
	["DELETE", "entities/e1", {"DATASET_PAYLOAD_DELETE"}],
	["POST", "entities/e1/attrs", {"DATASET_PAYLOAD_UPDATE"}],
	["DELETE", "entities/e1/attrs/temperature", {"DATASET_PAYLOAD_DELETE"}],
	["POST", "entityOperations/query", {"DATASET_PAYLOAD_READ"}],
	["POST", "entityOperations/create", {"DATASET_PAYLOAD_CREATE"}],
	["POST", "entityOperations/upsert", {"DATASET_PAYLOAD_CREATE", "DATASET_PAYLOAD_UPDATE"}],
	["POST", "entityOperations/merge", {"DATASET_PAYLOAD_UPDATE"}],
	["POST", "entityOperations/delete", {"DATASET_PAYLOAD_DELETE"}],
	["POST", "subscriptions", {"DATASET_PAYLOAD_READ"}],
	["PATCH", "subscriptions/s1", {"DATASET_PAYLOAD_READ"}],
	["GET", "temporal/entities/e1", {"DATASET_PAYLOAD_READ"}],
	["POST", "temporal/entityOperations/query", {"DATASET_PAYLOAD_READ"}],
	["PUT", "entities/e1/attrs/temperature", {"DATASET_PAYLOAD_UPDATE"}],
	["PATCH", "entities/e1/attrs/temperature", {"DATASET_PAYLOAD_UPDATE"}],
	["PATCH", "entities/e1/attrs", {"DATASET_PAYLOAD_UPDATE"}],
	["POST", "entityOperations/update", {"DATASET_PAYLOAD_UPDATE"}],
	["GET", "subscriptions", {"DATASET_PAYLOAD_READ"}],
	["GET", "subscriptions/s1", {"DATASET_PAYLOAD_READ"}],
	["DELETE", "subscriptions/s1", {"DATASET_PAYLOAD_READ"}],
	["GET", "attributes/temperature", {"DATASET_PAYLOAD_READ"}],
	["GET", "jsonldContexts/urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0:ParkingSpot", {"DATASET_PAYLOAD_READ"}],
]

all_ngsi_ld_permissions := [
	"DATASET_PAYLOAD_READ",
	"DATASET_PAYLOAD_CREATE",
	"DATASET_PAYLOAD_UPDATE",
	"DATASET_PAYLOAD_DELETE",
	"DATASET_SUBSCRIPTION_MANAGE",
]

mock_send_ngsi_ld_all(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(all_ngsi_ld_permissions, "DATASET", "dataset-abc")}

mock_send_ngsi_ld_payload_reader(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", "dataset-abc")}

mock_send_ngsi_ld_create_only(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ", "DATASET_PAYLOAD_CREATE"], "DATASET", "dataset-abc")}

mock_send_ngsi_ld_update_only(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ", "DATASET_PAYLOAD_UPDATE"], "DATASET", "dataset-abc")}

mock_send_ngsi_ld_other_dataset(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(all_ngsi_ld_permissions, "DATASET", "other-dataset")}

test_ngsi_ld_endpoints_require_their_permissions if {
	every entry in ngsi_ld_permission_matrix {
		result := authz.decision with http.send as mock_send_ngsi_ld_all
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(entry[0], entry[1])
		result.allow == true
		result.reason == "permission_granted"
		result.required_permissions == entry[2]
	}
}

# A reader may read and subscribe, but neither write nor see all subscriptions.
test_ngsi_ld_reader_cannot_write_or_manage if {
	every entry in ngsi_ld_permission_matrix {
		result := authz.decision with http.send as mock_send_ngsi_ld_payload_reader
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(entry[0], entry[1])
		expected := entry[2] == {"DATASET_PAYLOAD_READ"}
		result.allow == expected
	}
}

test_ngsi_ld_denied_for_other_dataset if {
	every entry in ngsi_ld_permission_matrix {
		result := authz.decision with http.send as mock_send_ngsi_ld_other_dataset
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(entry[0], entry[1])
		result.allow == false
	}
}

# Upsert needs CREATE and UPDATE: one of them alone is not enough (section 6).
test_ngsi_ld_upsert_needs_create_and_update if {
	every request in [["POST", "entityOperations/upsert"]] {
		create_only := authz.decision with http.send as mock_send_ngsi_ld_create_only
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(request[0], request[1])
		create_only.allow == false
		update_only := authz.decision with http.send as mock_send_ngsi_ld_update_only
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(request[0], request[1])
		update_only.allow == false
	}
}

# R-37: the replace of an entity (PUT /entities/{id}) needs only UPDATE (section 6, decision of
# 2026-10-19): UPDATE alone is allowed, CREATE alone is denied.
test_ngsi_ld_replace_needs_only_update if {
	update_only := authz.decision with http.send as mock_send_ngsi_ld_update_only
		with data.config as mock_http.mock_config
		with data.backends.frost_server.api_host as "api.localhost"
		with input as ngsi_ld_request("PUT", "entities/e1")
	update_only.allow == true
	create_only := authz.decision with http.send as mock_send_ngsi_ld_create_only
		with data.config as mock_http.mock_config
		with data.backends.frost_server.api_host as "api.localhost"
		with input as ngsi_ld_request("PUT", "entities/e1")
	create_only.allow == false
}

# A method the contract does not map (e.g. PUT on the query) and an unknown <rest> are denied.
test_ngsi_ld_unmapped_requests_denied if {
	every entry in [
		["PUT", "entityOperations/query"],
		["GET", "entityOperations/upsert"],
		["POST", "subscription-management"],
		["GET", "subscription-management"],
		["DELETE", "temporal/entities/e1"],
		["GET", "csourceRegistrations"],
		["GET", "jsonldContexts"],
		["POST", "jsonldContexts"],
		["DELETE", "jsonldContexts/u1"],
		["PUT", "jsonldContexts/u1"],
		["GET", "entityMap"],
		["GET", "csourceSubscriptions"],
		["POST", "notifications"],
		["GET", "temporal/entityOperations/query"],
		# G-11: methods the standard does not define on a collection or an item
		["POST", "subscriptions/s1"],
		["PATCH", "subscriptions"],
		["DELETE", "subscriptions"],
		["GET", "temporal/other"],
		["POST", "entities/e1"],
		["POST", "types"],
		["DELETE", "types/WeatherObserved"],
		["PUT", "entities/e1/attrs"],
		["DELETE", "entities/e1/attrs"],
		["POST", "entities/e1/attrs/temperature"],
		["PATCH", "entities"],
		["DELETE", "entities"],
	] {
		result := authz.decision with http.send as mock_send_ngsi_ld_all
			with data.config as mock_http.mock_config
			with data.backends.frost_server.api_host as "api.localhost"
			with input as ngsi_ld_request(entry[0], entry[1])
		result.allow == false
	}
}

mapping_item_write_requests := {
	"PUT": "/v1/datasets/dataset-abc/mappings/mapping-1",
	"DELETE": "/v1/datasets/dataset-abc/mappings/mapping-1",
}

test_mapping_item_writes_allowed_with_update if {
	every method, path in mapping_item_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_editor
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == true
		result.required_permissions == {"DATASET_UPDATE"}
	}
}

test_mapping_item_writes_denied_with_read_only if {
	every method, path in mapping_item_write_requests {
		result := authz.decision with http.send as mock_send_dataset_abc_reader
			with data.config as mock_http.mock_config
			with input as portal_request(method, path)
		result.allow == false
		result.reason == "permission_denied"
	}
}

# =============================================================================
# INSTALLATIONS
# =============================================================================
# An installation is a resource of the whole tenant: it has no scope of its own.
# Only a tenant-wide grant gives access. An install creates the artifacts of a
# package: Data structures and their first versions, Data sources, a Dataset and
# the sub-resources of the Dataset. So POST /v1/installations needs all
# permissions in installer_permissions (an AND list in data.json): the
# permissions that the API needs for the same work.

installer_permissions := [
	"INSTALLATION_CREATE",
	"DATASTRUCTURE_CREATE",
	"DATASTRUCTURE_UPDATE",
	"DATASOURCE_CREATE",
	"DATASET_CREATE",
	"DATASET_UPDATE",
]

# The installer permissions without the given one.
installer_permissions_without(name) := [permission | some permission in installer_permissions; permission != name]

mock_send_installation_reader(_) := {"status_code": 200, "body": mock_http.user_with_permissions(["INSTALLATION_READ"])}
mock_send_installer(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions)}
mock_send_installer_without_installation_create(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("INSTALLATION_CREATE"))}
mock_send_installer_without_datastructure_create(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("DATASTRUCTURE_CREATE"))}
mock_send_installer_without_datastructure_update(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("DATASTRUCTURE_UPDATE"))}
mock_send_installer_without_datasource_create(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("DATASOURCE_CREATE"))}
mock_send_installer_without_dataset_create(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("DATASET_CREATE"))}
mock_send_installer_without_dataset_update(_) := {"status_code": 200, "body": mock_http.user_with_permissions(installer_permissions_without("DATASET_UPDATE"))}
mock_send_pool_installer(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(installer_permissions, "DATAPOOL", "pool-1")}

test_installation_read_allowed_with_tenant_grant if {
	result := authz.decision with http.send as mock_send_installation_reader
		with data.config as mock_http.mock_config
		with input as portal_request("GET", "/v1/installations/installation-1")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {"INSTALLATION_READ"}
}

test_install_allowed_with_all_required_permissions if {
	result := authz.decision with http.send as mock_send_installer
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {permission | some permission in installer_permissions}
}

# The permission to install does not include the permission to create Data structures.
test_install_denied_without_datastructure_create if {
	result := authz.decision with http.send as mock_send_installer_without_datastructure_create
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to create Data structures does not include the permission to create their versions.
test_install_denied_without_datastructure_update if {
	result := authz.decision with http.send as mock_send_installer_without_datastructure_update
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# The permissions for the artifacts of a package do not include the permission to install.
test_install_denied_without_installation_create if {
	result := authz.decision with http.send as mock_send_installer_without_installation_create
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to install does not include the permission to create Data sources.
test_install_denied_without_datasource_create if {
	result := authz.decision with http.send as mock_send_installer_without_datasource_create
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to install does not include the permission to create Datasets.
test_install_denied_without_dataset_create if {
	result := authz.decision with http.send as mock_send_installer_without_dataset_create
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to create a Dataset does not include the permission to change it.
# The install adds Mappings, Data sinks, Pipelines, Styles and Layers to the Dataset.
test_install_denied_without_dataset_update if {
	result := authz.decision with http.send as mock_send_installer_without_dataset_update
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# A grant on one data pool is not tenant-wide, so it does not reach the installations.
test_install_denied_with_pool_grant if {
	result := authz.decision with http.send as mock_send_pool_installer
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

test_install_denied_unauthenticated if {
	result := authz.decision with input as portal_request_no_auth("POST", "/v1/installations")
	result.allow == false
}

# An uninstall removes what the install created: the Dataset with its
# sub-resources, the Data sources and the Data structures. So
# DELETE /v1/installations/{id} needs all permissions in uninstaller_permissions
# (an AND list in data.json): the permissions that the API needs to delete
# the same artifacts.

uninstaller_permissions := [
	"INSTALLATION_DELETE",
	"DATASET_DELETE",
	"DATASOURCE_DELETE",
	"DATASTRUCTURE_DELETE",
]

# The uninstaller permissions without the given one.
uninstaller_permissions_without(name) := [permission | some permission in uninstaller_permissions; permission != name]

mock_send_uninstaller(_) := {"status_code": 200, "body": mock_http.user_with_permissions(uninstaller_permissions)}
mock_send_uninstaller_without_installation_delete(_) := {"status_code": 200, "body": mock_http.user_with_permissions(uninstaller_permissions_without("INSTALLATION_DELETE"))}
mock_send_uninstaller_without_dataset_delete(_) := {"status_code": 200, "body": mock_http.user_with_permissions(uninstaller_permissions_without("DATASET_DELETE"))}
mock_send_uninstaller_without_datasource_delete(_) := {"status_code": 200, "body": mock_http.user_with_permissions(uninstaller_permissions_without("DATASOURCE_DELETE"))}
mock_send_uninstaller_without_datastructure_delete(_) := {"status_code": 200, "body": mock_http.user_with_permissions(uninstaller_permissions_without("DATASTRUCTURE_DELETE"))}
mock_send_pool_uninstaller(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(uninstaller_permissions, "DATAPOOL", "pool-1")}

test_uninstall_allowed_with_all_required_permissions if {
	result := authz.decision with http.send as mock_send_uninstaller
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {permission | some permission in uninstaller_permissions}
}

# The permissions for the artifacts of a package do not include the permission to uninstall.
test_uninstall_denied_without_installation_delete if {
	result := authz.decision with http.send as mock_send_uninstaller_without_installation_delete
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to uninstall does not include the permission to delete Datasets.
test_uninstall_denied_without_dataset_delete if {
	result := authz.decision with http.send as mock_send_uninstaller_without_dataset_delete
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to uninstall does not include the permission to delete Data sources.
test_uninstall_denied_without_datasource_delete if {
	result := authz.decision with http.send as mock_send_uninstaller_without_datasource_delete
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# The permission to uninstall does not include the permission to delete Data structures.
test_uninstall_denied_without_datastructure_delete if {
	result := authz.decision with http.send as mock_send_uninstaller_without_datastructure_delete
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# The permissions to install do not include the permission to uninstall.
test_uninstall_denied_with_installer_permissions if {
	result := authz.decision with http.send as mock_send_installer
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# A grant on one data pool is not tenant-wide, so it does not reach the installations.
test_uninstall_denied_with_pool_grant if {
	result := authz.decision with http.send as mock_send_pool_uninstaller
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

test_uninstall_denied_unauthenticated if {
	result := authz.decision with input as portal_request_no_auth("DELETE", "/v1/installations/installation-1")
	result.allow == false
}

# =============================================================================
# INSTALLATIONS IN A DATA POOL
# =============================================================================
# The same permissions as above, under the path of a data pool. The {id} of the
# data pool is the scopeId, so a grant on the data pool is sufficient. OPA does
# not see in which data pool an installation is: the backend answers 404 for an
# installation of another data pool.

mock_send_pool_reader(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["INSTALLATION_READ"], "DATAPOOL", "pool-1")}
mock_send_pool_installer_without_datastructure_create(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(installer_permissions_without("DATASTRUCTURE_CREATE"), "DATAPOOL", "pool-1")}

test_install_in_pool_allowed_with_pool_grant if {
	result := authz.decision with http.send as mock_send_pool_installer
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datapools/pool-1/installations")
	result.allow == true
	result.reason == "permission_granted"
	result.required_permissions == {permission | some permission in installer_permissions}
	result.headers["X-Allowed-Scope-Ids"] == "pool-1"
}

test_install_in_pool_allowed_with_tenant_grant if {
	result := authz.decision with http.send as mock_send_installer
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datapools/pool-1/installations")
	result.allow == true
	result.headers["X-Allowed-Scope-Ids"] == "*"
}

# A grant on one data pool does not reach another data pool.
test_install_in_pool_denied_with_grant_on_other_pool if {
	result := authz.decision with http.send as mock_send_pool_installer
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datapools/pool-2/installations")
	result.allow == false
	result.reason == "permission_denied"
}

# In a data pool too, the install needs all permissions of the AND list.
test_install_in_pool_denied_without_datastructure_create if {
	result := authz.decision with http.send as mock_send_pool_installer_without_datastructure_create
		with data.config as mock_http.mock_config
		with input as portal_request("POST", "/v1/datapools/pool-1/installations")
	result.allow == false
	result.reason == "permission_denied"
}

test_install_in_pool_denied_unauthenticated if {
	result := authz.decision with input as portal_request_no_auth("POST", "/v1/datapools/pool-1/installations")
	result.allow == false
}

test_installations_of_pool_read_allowed_with_pool_grant if {
	every path in {"/v1/datapools/pool-1/installations", "/v1/datapools/pool-1/installations/installation-1"} {
		result := authz.decision with http.send as mock_send_pool_reader
			with data.config as mock_http.mock_config
			with input as portal_request("GET", path)
		result.allow == true
		result.required_permissions == {"INSTALLATION_READ"}
		result.headers["X-Allowed-Scope-Ids"] == "pool-1"
	}
}

test_installations_of_pool_read_denied_with_grant_on_other_pool if {
	result := authz.decision with http.send as mock_send_pool_reader
		with data.config as mock_http.mock_config
		with input as portal_request("GET", "/v1/datapools/pool-2/installations")
	result.allow == false
	result.reason == "permission_denied"
}

test_uninstall_in_pool_allowed_with_pool_grant if {
	result := authz.decision with http.send as mock_send_pool_uninstaller
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/datapools/pool-1/installations/installation-1")
	result.allow == true
	result.required_permissions == {permission | some permission in uninstaller_permissions}
	result.headers["X-Allowed-Scope-Ids"] == "pool-1"
}

test_uninstall_in_pool_denied_with_grant_on_other_pool if {
	result := authz.decision with http.send as mock_send_pool_uninstaller
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/datapools/pool-2/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}

# The permissions to install do not include the permission to uninstall, also in a data pool.
test_uninstall_in_pool_denied_with_installer_permissions if {
	result := authz.decision with http.send as mock_send_pool_installer
		with data.config as mock_http.mock_config
		with input as portal_request("DELETE", "/v1/datapools/pool-1/installations/installation-1")
	result.allow == false
	result.reason == "permission_denied"
}
