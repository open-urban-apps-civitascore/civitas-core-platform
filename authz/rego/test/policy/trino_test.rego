# Tests for trino.rego — Trino system access control entry point.

package civitas.trino_test

import rego.v1

import data.civitas.trino
import data.test.helpers.mock_http

_allow_all_data := {"data_permissions": null}

_enforced_data := {"data_permissions": ["DATASET_READ", "DATASET_PAYLOAD_READ"]}

_digit_first_dataset_id := "5b3f7428-9004-4b76-becc-1538eb3b8388"

# The static name that CORE stores for the dataset; OPA resolves it through the AuthZ repository.
_digit_first_schema := "temperature_readings_1538eb3b"

# The physical UUID schema of the same dataset. Trino must not give access through it.
_uuid_schema := "ds_5b3f7428_9004_4b76_becc_1538eb3b8388"

# =============================================================================
# ALLOW-ALL GATE
# =============================================================================

test_allowed_when_allowall_data_mounted if {
	trino.allow with data.backends.trino as _allow_all_data
		with input as {"action": {"operation": "ExecuteQuery"}}
}

test_denied_when_real_data_mounted_no_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with input as {"action": {"operation": "ExecuteQuery"}}
}

test_denied_when_backend_data_missing if {
	not trino.allow with data.backends as {}
		with input as {"action": {"operation": "ExecuteQuery"}}
}

# =============================================================================
# MOCKS — dispatch by URL; a single evaluation can touch the user-context and
# (for DATAPOOL union) dataset-pool endpoints.
# =============================================================================

mock_dataset_routes(req, dataset_id, pool_id, open_data, available) := {"status_code": 200, "body": {
	"datasetId": dataset_id,
	"schemaName": _digit_first_schema,
	"poolId": pool_id,
	"openDataAccess": open_data,
	"available": available,
}} if {
	endswith(req.url, concat("", ["/schema/", _digit_first_schema]))
}

mock_dataset_routes(req, _, _, _, _) := {"status_code": 404, "body": {}} if {
	contains(req.url, "/schema/")
	not endswith(req.url, concat("", ["/schema/", _digit_first_schema]))
}

mock_dataset_routes(req, dataset_id, pool_id, open_data, available) := {"status_code": 200, "body": {
	"datasetId": dataset_id,
	"schemaName": "temperature_readings_1538eb3b",
	"poolId": pool_id,
	"openDataAccess": open_data,
	"available": available,
}} if {
	contains(req.url, dataset_id)
}

mock_send_dataset_read(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", _digit_first_dataset_id)} if {
	contains(req.url, "user-context")
}

mock_send_dataset_read(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, false, false)

# The same DATASET-scoped reader, for a dataset that is released and available.
mock_send_dataset_read_available(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", _digit_first_dataset_id)} if {
	contains(req.url, "user-context")
}

mock_send_dataset_read_available(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, false, true)

mock_send_datapool_in_pool_available(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_in_pool_available(req) := mock_dataset_routes(req, _digit_first_dataset_id, "pool-1", false, true)

mock_send_tenant_read(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

mock_send_tenant_read(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, false, false)

mock_send_no_permissions(_) := {"status_code": 200, "body": mock_http.user_no_permissions}

mock_send_datapool_in_pool(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_in_pool(req) := mock_dataset_routes(req, _digit_first_dataset_id, "pool-1", false, false)

mock_send_datapool_other_pool(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_other_pool(req) := mock_dataset_routes(req, _digit_first_dataset_id, "pool-2", false, false)

mock_send_valid_target(_) := {"status_code": 200, "body": {"userId": "u2", "externalId": "u2", "groups": []}}

mock_send_unresolvable_target(_) := {"status_code": 404, "body": {}}

mock_send_open_dataset_attrs(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, true, true)

# Closed, but available: the deny must come from "closed", not from an unresolved schema.
mock_send_closed_dataset_attrs(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, false, true)

mock_send_open_unavailable_dataset_attrs(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, true, false)

# =============================================================================
# IMPERSONATE_USER
# =============================================================================

test_impersonate_allowed_from_trusted_account if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "u2"}}},
		}
}

test_impersonate_denied_from_untrusted_account if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "some_random_user"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "u2"}}},
		}
}

test_impersonate_denied_for_unresolvable_target if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unresolvable_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "nobody"}}},
		}
}

test_impersonators_configurable_via_data_config if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as object.union(mock_http.mock_config, {"trino_impersonator_users": ["custom_service_account"]})
		with input as {
			"context": {"identity": {"user": "custom_service_account"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "u2"}}},
		}
}

# =============================================================================
# CATALOG/QUERY-LEVEL ACTIONS (no dataset-scoped resource)
# =============================================================================

test_execute_query_allowed_when_authenticated if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "ExecuteQuery"},
		}
}

test_access_catalog_allowed_when_authenticated if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "AccessCatalog", "resource": {"catalog": {"name": "geodata"}}},
		}
}

test_execute_query_denied_when_unresolvable_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unresolvable_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "ExecuteQuery"},
		}
}

test_catalog_actions_allowed_for_trusted_raw_superset_identity if {
	every op in {"ExecuteQuery", "FilterCatalogs", "ShowSchemas"} {
		trino.allow with data.backends.trino as _enforced_data
			with input as {
				"context": {"identity": {"user": "superset_trino"}},
				"action": {"operation": op},
			}
	}
	trino.allow with data.backends.trino as _enforced_data
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "AccessCatalog", "resource": {"catalog": {"name": "geodata"}}},
		}
}

test_show_create_schema_without_schema_resource_denied_for_raw_superset_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ShowCreateSchema"},
		}
}

# =============================================================================
# SCHEMA/TABLE ACTIONS — non-Civitas schema
# =============================================================================

test_filter_schemas_allowed_for_information_schema if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": "geodata", "schemaName": "information_schema"}}},
		}
}

# =============================================================================
# SCHEMA/TABLE ACTIONS — real Civitas dataset schema
# =============================================================================

test_select_from_columns_granted_via_matching_dataset if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read_available
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

test_filter_tables_denied_no_permissions if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "FilterTables", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

test_filter_schemas_granted_via_tenant_cascade if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_tenant_read
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": "geodata", "schemaName": _digit_first_schema}}},
		}
}

# An unscoped (scopeType=null) assignment is a SYSTEM role, e.g. Tenant Admin — distinct from a
# TENANT-scoped DATA role — and must NOT cascade to dataset-scoped permissions here, unlike
# permission_eval.rego's REST API scope inheritance (see has_tenant_permission's comment).
mock_send_unscoped_read(_) := {"status_code": 200, "body": mock_http.user_with_unscoped_permissions(["DATASET_PAYLOAD_READ"])}

test_filter_schemas_denied_via_unscoped_system_role if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unscoped_read
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": "geodata", "schemaName": _digit_first_schema}}},
		}
}

test_show_columns_granted_via_datapool_union if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_datapool_in_pool
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "ShowColumns", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

test_show_create_table_denied_different_pool if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_datapool_other_pool
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "ShowCreateTable", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

test_select_from_columns_granted_for_open_data_without_identity if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_open_dataset_attrs
		with data.config as mock_http.mock_config
		with input as {
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

test_frost_schema_select_granted_for_matching_dataset if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read_available
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "sensordata",
				"schemaName": _digit_first_schema,
				"tableName": "observations_scoped",
			}}},
		}
}

test_frost_shared_schema_denied_to_regular_user if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "sensordata",
				"schemaName": "frost_scoped",
				"tableName": "observations_scoped",
			}}},
		}
}

test_select_from_columns_denied_for_closed_data_without_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_closed_dataset_attrs
		with data.config as mock_http.mock_config
		with input as {
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _digit_first_schema,
				"tableName": "baeume",
			}}},
		}
}

# An open dataset whose release was taken back gives anonymous users neither data nor metadata.
test_anonymous_denied_for_open_data_that_is_not_available if {
	every op in {"SelectFromColumns", "FilterColumns", "FilterTables", "ShowColumns", "ShowCreateTable", "ShowTables"} {
		every catalog in {"geodata", "sensordata"} {
			not trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_open_unavailable_dataset_attrs
				with data.config as mock_http.mock_config
				with input as {
					"action": {"operation": op, "resource": {"table": {
						"catalogName": catalog,
						"schemaName": _digit_first_schema,
						"tableName": "baeume",
					}}},
				}
		}
	}
}

# The physical UUID schema is not a dataset schema in Trino: only the static name gives access.
test_select_from_physical_uuid_schema_denied_with_dataset_permission if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "u1"}},
			"action": {"operation": "SelectFromColumns", "resource": {"table": {
				"catalogName": "geodata",
				"schemaName": _uuid_schema,
				"tableName": "baeume",
			}}},
		}
}

# =============================================================================
# LOCAL ADMIN BYPASS (config-adapter's own Superset identity)
# =============================================================================
# No http.send/data.config mocking needed for the default-identity cases: without
# data.config.authz_repository_url mounted, fetch_context's own url binding is undefined, so the
# normal permission paths are simply undefined (not an error) — exactly like
# test_catalog_actions_allowed_for_trusted_raw_superset_identity above relies on. Only the
# local-admin-specific allow branch can fire.

test_impersonate_allowed_for_local_admin_target if {
	trino.allow with data.backends.trino as _enforced_data
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "civitas-config-adapter"}}},
		}
}

test_impersonate_local_admin_target_denied_from_untrusted_account if {
	not trino.allow with data.backends.trino as _enforced_data
		with input as {
			"context": {"identity": {"user": "some_random_user"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "civitas-config-adapter"}}},
		}
}

_local_admin := "civitas-config-adapter"

# A DRAFT dataset: not open, not available, no reader. The bypass must still see its metadata.
mock_send_draft_dataset_attrs(req) := mock_dataset_routes(req, _digit_first_dataset_id, null, false, false)

_local_admin_input(op, resource) := {
	"context": {"identity": {"user": _local_admin}},
	"action": {"operation": op, "resource": resource},
}

_local_admin_table(catalog, schema, table) := {"table": {"catalogName": catalog, "schemaName": schema, "tableName": table}}

test_catalog_actions_allowed_for_local_admin_identity if {
	trino.allow with data.backends.trino as _enforced_data
		with input as {"context": {"identity": {"user": _local_admin}}, "action": {"operation": "ExecuteQuery"}}
	every op in {"AccessCatalog", "FilterCatalogs", "ShowSchemas"} {
		every catalog in {"geodata", "sensordata"} {
			trino.allow with data.backends.trino as _enforced_data
				with input as _local_admin_input(op, {"catalog": {"name": catalog}})
		}
	}
}

# Review finding F-03: the bypass has no access outside the two CORE catalogs. The system
# catalog is the one exception, for system.metadata.table_comments only (see below).
test_catalog_actions_denied_for_local_admin_outside_core_catalogs if {
	every op in {"AccessCatalog", "FilterCatalogs", "ShowSchemas"} {
		not trino.allow with data.backends.trino as _enforced_data
			with input as _local_admin_input(op, {"catalog": {"name": "postgresql"}})
		not trino.allow with data.backends.trino as _enforced_data
			with input as {"context": {"identity": {"user": _local_admin}}, "action": {"operation": op}}
	}
}

# Superset reads system.metadata.table_comments when the saga registers a Dataset table. The
# row filter limits the rows to the Dataset schemas (trino_row_filters_test).
test_table_comments_allowed_for_local_admin_identity if {
	every op in {"AccessCatalog", "FilterCatalogs"} {
		trino.allow with data.backends.trino as _enforced_data
			with input as _local_admin_input(op, {"catalog": {"name": "system"}})
	}
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns"} {
		trino.allow with data.backends.trino as _enforced_data
			with input as _local_admin_input(op, _local_admin_table("system", "metadata", "table_comments"))
	}
	not trino.allow with data.backends.trino as _enforced_data
		with input as _local_admin_input("ShowSchemas", {"catalog": {"name": "system"}})
}

test_schema_scoped_actions_allowed_for_local_admin_identity if {
	every op in {"FilterSchemas", "ShowCreateSchema", "ShowTables"} {
		every catalog in {"geodata", "sensordata"} {
			trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_draft_dataset_attrs
				with data.config as mock_http.mock_config
				with input as _local_admin_input(op, {"schema": {"catalogName": catalog, "schemaName": _digit_first_schema}})
		}
	}
}

# SelectFromColumns stays allowed on a Dataset table, so Superset can find the columns of a
# virtual (FROST) dataset; the row filter "false" gives the bypass no rows (trino_row_filters_test).
test_table_scoped_actions_allowed_for_local_admin_identity if {
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowCreateTable"} {
		every catalog in {"geodata", "sensordata"} {
			trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_draft_dataset_attrs
				with data.config as mock_http.mock_config
				with input as _local_admin_input(op, _local_admin_table(catalog, _digit_first_schema, "baeume"))
		}
	}
}

test_schema_scoped_actions_denied_for_local_admin_on_other_schemas if {
	every op in {"FilterSchemas", "ShowCreateSchema", "ShowTables"} {
		every schema in {"public", "pgconfig", _uuid_schema} {
			not trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_draft_dataset_attrs
				with data.config as mock_http.mock_config
				with input as _local_admin_input(op, {"schema": {"catalogName": "geodata", "schemaName": schema}})
		}
	}
}

test_table_scoped_actions_denied_for_local_admin_outside_dataset_schemas if {
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowCreateTable"} {
		every resource in [
			_local_admin_table("geodata", "public", "spatial_ref_sys"),
			_local_admin_table("geodata", _uuid_schema, "baeume"),
			_local_admin_table("sensordata", "frost_scoped", "observations_scoped"),
			_local_admin_table("system", "runtime", "queries"),
			_local_admin_table("system", "metadata", "materialized_views"),
			_local_admin_table("postgresql", _digit_first_schema, "baeume"),
		] {
			not trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_draft_dataset_attrs
				with data.config as mock_http.mock_config
				with input as _local_admin_input(op, resource)
		}
	}
}

# Superset reflects a physical (PostGIS) dataset through information_schema of the catalog.
test_information_schema_allowed_for_local_admin_in_core_catalogs if {
	every catalog in {"geodata", "sensordata"} {
		trino.allow with data.backends.trino as _enforced_data
			with input as _local_admin_input("FilterSchemas", {"schema": {"catalogName": catalog, "schemaName": "information_schema"}})
		every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"} {
			every table in {"schemata", "tables", "columns"} {
				trino.allow with data.backends.trino as _enforced_data
					with input as _local_admin_input(op, _local_admin_table(catalog, "information_schema", table))
			}
		}
	}
}

test_information_schema_denied_for_local_admin_in_other_catalogs if {
	not trino.allow with data.backends.trino as _enforced_data
		with input as _local_admin_input("FilterSchemas", {"schema": {"catalogName": "postgresql", "schemaName": "information_schema"}})
	not trino.allow with data.backends.trino as _enforced_data
		with input as _local_admin_input("SelectFromColumns", _local_admin_table("postgresql", "information_schema", "tables"))
	not trino.allow with data.backends.trino as _enforced_data
		with input as _local_admin_input("SelectFromColumns", _local_admin_table("geodata", "information_schema", "views"))
}

# An operator disables the bypass with trino_local_admin_user = "".
test_local_admin_bypass_disabled_with_empty_config if {
	not trino.is_local_admin with data.config as {"trino_local_admin_user": ""}
		with input as {"context": {"identity": {"user": _local_admin}}}
	not trino.is_local_admin with data.config as {"trino_local_admin_user": ""}
		with input as {"context": {"identity": {"user": ""}}}
	not trino.allow with data.backends.trino as _enforced_data
		with data.config as {"trino_local_admin_user": ""}
		with input as {"context": {"identity": {"user": _local_admin}}, "action": {"operation": "ExecuteQuery"}}
	not trino.allow with data.backends.trino as _enforced_data
		with data.config as {"trino_local_admin_user": ""}
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": ""}}},
		}
}

test_local_admin_bypass_configurable_via_data_config if {
	trino.allow with data.backends.trino as _enforced_data
		with data.config as {"trino_local_admin_user": "custom-adapter"}
		with input as {
			"context": {"identity": {"user": "custom-adapter"}},
			"action": {"operation": "ExecuteQuery"},
		}
}

test_default_local_admin_user_denied_once_overridden if {
	not trino.allow with data.backends.trino as _enforced_data
		with data.config as {"trino_local_admin_user": "custom-adapter"}
		with input as {
			"context": {"identity": {"user": "civitas-config-adapter"}},
			"action": {"operation": "ExecuteQuery"},
		}
}

# =============================================================================
# SERVICE PRINCIPAL HARDENING
# =============================================================================
# Human principals are Keycloak subjects (UUIDs, Trino OAuth2 principal-field=sub). Service
# principals are fixed technical names and must never be UUID-shaped, so neither can pose as the
# other.

_human_subject := "0b1c2d3e-4f50-4a6b-8c7d-9e0f1a2b3c4d"

test_uuid_shaped_impersonator_from_config_is_ignored if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as object.union(mock_http.mock_config, {"trino_impersonator_users": [_human_subject]})
		with input as {
			"context": {"identity": {"user": _human_subject}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "u2"}}},
		}
}

test_uuid_shaped_local_admin_from_config_is_ignored if {
	not trino.is_local_admin with data.config as object.union(mock_http.mock_config, {"trino_local_admin_user": _human_subject})
		with input as {"context": {"identity": {"user": _human_subject}}}
}

test_human_subject_cannot_impersonate if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": _human_subject}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "u2"}}},
		}
}

# Impersonating another service principal would escalate to that principal's bypass.
test_impersonating_service_principal_denied if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_valid_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "superset_trino"}}},
		}
}

# The local-admin bypass must never coincide with an impersonator account.
test_local_admin_equal_to_impersonator_is_ignored if {
	not trino.is_local_admin with data.config as object.union(mock_http.mock_config, {"trino_local_admin_user": "superset_trino"})
		with input as {"context": {"identity": {"user": "superset_trino"}}}
}

# =============================================================================
# INPUT VALIDATION — caller-controlled names never alter AuthZ Repository URLs
# =============================================================================

mock_send_schema_traversal(req) := {"status_code": 200, "body": {"datasetId": _digit_first_dataset_id}} if {
	contains(req.url, "/schema/")
}

test_schema_lookup_rejects_path_characters if {
	not trino.resolved_dataset_id with data.backends.trino as _enforced_data
		with http.send as mock_send_schema_traversal
		with data.config as mock_http.mock_config
		with input as {"action": {
			"operation": "FilterSchemas",
			"resource": {"schema": {"catalogName": "sensordata", "schemaName": "../5b3f7428-9004-4b76-becc-1538eb3b8388"}},
		}}
}

test_schema_lookup_accepts_readable_schema if {
	trino.resolved_dataset_id == _digit_first_dataset_id with data.backends.trino as _enforced_data
		with http.send as mock_send_schema_traversal
		with data.config as mock_http.mock_config
		with input as {"action": {
			"operation": "FilterSchemas",
			"resource": {"schema": {"catalogName": "sensordata", "schemaName": "temperature_readings_1538eb3b"}},
		}}
}

mock_record_impersonation_target(req) := {"status_code": 200, "body": {"userId": "u2", "externalId": "u2", "groups": []}} if {
	endswith(req.url, "/user-context/u2")
}

test_impersonation_target_with_path_characters_denied if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_record_impersonation_target
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "superset_trino"}},
			"action": {"operation": "ImpersonateUser", "resource": {"user": {"user": "x/../u2"}}},
		}
}

# =============================================================================
# AVAILABILITY: Trino returns no data of a dataset that is not available
# =============================================================================

_select_input(catalog, table) := {
	"context": {"identity": {"user": "u1"}},
	"action": {"operation": "SelectFromColumns", "resource": {"table": {
		"catalogName": catalog,
		"schemaName": _digit_first_schema,
		"tableName": table,
	}}},
}

test_geodata_select_denied_when_dataset_not_available if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as _select_input("geodata", "baeume")
}

test_frost_select_denied_when_dataset_not_available if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as _select_input("sensordata", "observations_scoped")
}

test_datapool_select_denied_when_dataset_not_available if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_datapool_in_pool
		with data.config as mock_http.mock_config
		with input as _select_input("geodata", "baeume")
}

test_datapool_select_granted_when_dataset_available if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_datapool_in_pool_available
		with data.config as mock_http.mock_config
		with input as _select_input("geodata", "baeume")
}

# Readers keep the metadata of a dataset that is not available, so that its dashboards can still
# be configured; only the data is blocked.
test_metadata_allowed_when_dataset_not_available if {
	every op in {"FilterColumns", "FilterTables", "ShowColumns", "ShowCreateTable", "ShowTables"} {
		every catalog in {"geodata", "sensordata"} {
			trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_dataset_read
				with data.config as mock_http.mock_config
				with input as {
					"context": {"identity": {"user": "u1"}},
					"action": {"operation": op, "resource": {"table": {
						"catalogName": catalog,
						"schemaName": _digit_first_schema,
						"tableName": "baeume",
					}}},
				}
		}
	}
}

# =============================================================================
# RULES WITHOUT A TEST BEFORE (review finding F-09)
# =============================================================================

_user_input(user, op, resource) := {
	"context": {"identity": {"user": user}},
	"action": {"operation": op, "resource": resource},
}

_table(catalog, schema, table) := {"table": {"catalogName": catalog, "schemaName": schema, "tableName": table}}

test_filter_catalogs_allowed_when_authenticated if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "FilterCatalogs", {"catalog": {"name": "geodata"}})
}

test_filter_catalogs_denied_when_unresolvable_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unresolvable_target
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "FilterCatalogs", {"catalog": {"name": "geodata"}})
}

# The system catalog is open to an authenticated user only for the table comments.
test_access_system_catalog_allowed_when_authenticated if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "AccessCatalog", {"catalog": {"name": "system"}})
}

test_access_catalog_denied_for_other_catalog_or_without_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "AccessCatalog", {"catalog": {"name": "postgresql"}})
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unresolvable_target
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "AccessCatalog", {"catalog": {"name": "system"}})
}

test_table_comments_allowed_when_authenticated if {
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"} {
		trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_no_permissions
			with data.config as mock_http.mock_config
			with input as _user_input("u1", op, _table("system", "metadata", "table_comments"))
	}
}

test_other_system_tables_denied_when_authenticated if {
	every resource in [
		_table("system", "runtime", "queries"),
		_table("system", "metadata", "catalogs"),
		_table("system", "jdbc", "tables"),
	] {
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_no_permissions
			with data.config as mock_http.mock_config
			with input as _user_input("u1", "SelectFromColumns", resource)
	}
}

test_table_comments_denied_without_identity if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_unresolvable_target
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "SelectFromColumns", _table("system", "metadata", "table_comments"))
}

test_geodata_information_schema_allowed_when_authenticated if {
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"} {
		every table in {"schemata", "tables", "columns"} {
			trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_no_permissions
				with data.config as mock_http.mock_config
				with input as _user_input("u1", op, _table("geodata", "information_schema", table))
		}
	}
}

test_information_schema_denied_for_other_tables_catalogs_or_without_identity if {
	every resource in [
		_table("geodata", "information_schema", "views"),
		_table("sensordata", "information_schema", "views"),
		_table("postgresql", "information_schema", "tables"),
	] {
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_no_permissions
			with data.config as mock_http.mock_config
			with input as _user_input("u1", "SelectFromColumns", resource)
	}
	every catalog in {"geodata", "sensordata"} {
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_unresolvable_target
			with data.config as mock_http.mock_config
			with input as _user_input("u1", "SelectFromColumns", _table(catalog, "information_schema", "schemata"))
	}
}

test_frost_information_schema_select_allowed_when_authenticated if {
	every table in {"schemata", "tables", "columns"} {
		trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_no_permissions
			with data.config as mock_http.mock_config
			with input as _user_input("u1", "SelectFromColumns", _table("sensordata", "information_schema", table))
	}
}

test_filter_schemas_allowed_for_frost_reader if {
	trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "FilterSchemas", {"schema": {"catalogName": "sensordata", "schemaName": _digit_first_schema}})
}

test_filter_schemas_denied_for_frost_user_without_right if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as _user_input("u1", "FilterSchemas", {"schema": {"catalogName": "sensordata", "schemaName": _digit_first_schema}})
}

test_open_data_filter_schemas_allowed_without_identity if {
	every catalog in {"geodata", "sensordata"} {
		trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_open_dataset_attrs
			with data.config as mock_http.mock_config
			with input as {"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": catalog, "schemaName": _digit_first_schema}}}}
	}
}

test_open_data_filter_schemas_denied_when_closed_unavailable_or_other_catalog if {
	every catalog in {"geodata", "sensordata"} {
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_closed_dataset_attrs
			with data.config as mock_http.mock_config
			with input as {"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": catalog, "schemaName": _digit_first_schema}}}}
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_open_unavailable_dataset_attrs
			with data.config as mock_http.mock_config
			with input as {"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": catalog, "schemaName": _digit_first_schema}}}}
	}
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_open_dataset_attrs
		with data.config as mock_http.mock_config
		with input as {"action": {"operation": "FilterSchemas", "resource": {"schema": {"catalogName": "postgresql", "schemaName": _digit_first_schema}}}}
}

test_open_data_frost_table_allowed_without_identity if {
	every op in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowCreateTable", "ShowTables"} {
		trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_open_dataset_attrs
			with data.config as mock_http.mock_config
			with input as {"action": {"operation": op, "resource": _table("sensordata", _digit_first_schema, "observations_scoped")}}
	}
}

test_open_data_frost_table_denied_when_closed if {
	not trino.allow with data.backends.trino as _enforced_data
		with http.send as mock_send_closed_dataset_attrs
		with data.config as mock_http.mock_config
		with input as {"action": {"operation": "SelectFromColumns", "resource": _table("sensordata", _digit_first_schema, "observations_scoped")}}
}

# Write operations and the PostgreSQL pass-through function (system.query) are never allowed:
# not to a tenant-wide reader, not to Superset's service account, not to the local-admin identity.
_write_requests := [
	{"operation": "ExecuteTableFunction", "resource": {"function": {"catalogName": "geodata", "schemaName": "system", "functionName": "query"}}},
	{"operation": "CreateTable", "resource": _table("geodata", _digit_first_schema, "neu")},
	{"operation": "InsertIntoTable", "resource": _table("geodata", _digit_first_schema, "baeume")},
	{"operation": "CreateView", "resource": _table("geodata", _digit_first_schema, "neu")},
	{"operation": "CreateTable", "resource": _table("sensordata", _digit_first_schema, "neu")},
	{"operation": "InsertIntoTable", "resource": _table("sensordata", _digit_first_schema, "observations_scoped")},
	{"operation": "SetSystemSessionProperty", "resource": {"systemSessionProperty": {"name": "query_max_memory"}}},
]

test_write_operations_denied_for_tenant_reader if {
	every request in _write_requests {
		not trino.allow with data.backends.trino as _enforced_data
			with http.send as mock_send_tenant_read
			with data.config as mock_http.mock_config
			with input as {"context": {"identity": {"user": "u1"}}, "action": request}
	}
}

test_write_operations_denied_for_service_identities if {
	every user in {"superset_trino", "civitas-config-adapter"} {
		every request in _write_requests {
			not trino.allow with data.backends.trino as _enforced_data
				with http.send as mock_send_draft_dataset_attrs
				with data.config as mock_http.mock_config
				with input as {"context": {"identity": {"user": user}}, "action": request}
		}
	}
}
