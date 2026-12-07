# Tests for dataset-schema and metadata row filters in trino_row_filters.rego.

package civitas.trino_row_filters_test

import rego.v1

import data.civitas.trino.row_filters
import data.test.helpers.mock_http

_enforced_data := {"data_permissions": ["DATASET_PAYLOAD_READ"]}
_allow_all_data := {"data_permissions": null}

_dataset_id := "5b3f7428-9004-4b76-becc-1538eb3b8388"
_dataset_schema := "temperature_readings_1538eb3b"

dataset_table_request(user) := {
	"context": {"identity": {"user": user}},
	"action": {
		"operation": "SelectFromColumns",
		"resource": {"table": {"catalogName": "sensordata", "schemaName": _dataset_schema, "tableName": "observations_scoped"}},
	},
}

shared_source_request(user) := {
	"context": {"identity": {"user": user}},
	"action": {
		"operation": "SelectFromColumns",
		"resource": {"table": {"catalogName": "sensordata", "schemaName": "frost_scoped", "tableName": "observations_scoped"}},
	},
}

# The AuthZ repository resolves the static name of the dataset to its id.
_schema_lookup := {"status_code": 200, "body": {"datasetId": _dataset_id}}

mock_send_dataset_read(req) := _schema_lookup if {
	contains(req.url, "/schema/")
}

mock_send_dataset_read(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", _dataset_id)} if {
	not contains(req.url, "/schema/")
}

mock_send_no_permissions(req) := _schema_lookup if {
	contains(req.url, "/schema/")
}

mock_send_no_permissions(req) := {"status_code": 200, "body": mock_http.user_no_permissions} if {
	not contains(req.url, "/schema/")
}

mock_send_public_dataset(req) := _schema_lookup if {
	contains(req.url, "/schema/")
}

mock_send_public_dataset(req) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": true, "available": true}} if {
	contains(req.url, "dataset-pool")
	not contains(req.url, "/schema/")
}

test_allow_all_returns_true_for_shared_source if {
	row_filters.result == [{"expression": "true"}] with data.backends.trino as _allow_all_data
		with input as shared_source_request("u1")
}

test_dataset_read_permission_allows_own_frost_view if {
	row_filters.result == [{"expression": "true"}] with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as dataset_table_request("u1")
}

test_unreadable_frost_view_gets_false_row_filter if {
	row_filters.result == [{"expression": "false"}] with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as dataset_table_request("u1")
}

test_public_available_frost_view_allows_anonymous_query if {
	row_filters.result == [{"expression": "true"}] with data.backends.trino as _enforced_data
		with http.send as mock_send_public_dataset
		with data.config as mock_http.mock_config
		with input as dataset_table_request("")
}

test_shared_source_schema_is_denied_when_enforced if {
	row_filters.result == [{"expression": "false"}] with data.backends.trino as _enforced_data
		with input as shared_source_request("u1")
}

# Schema names end up inside SQL string literals. A name outside DatasetSchemaNames' alphabet is
# dropped from the filter instead of being quoted into it.
mock_send_tenant_reader_with_unsafe_schema(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

mock_send_tenant_reader_with_unsafe_schema(req) := {"status_code": 200, "body": [
	{"datasetId": "5b3f7428-9004-4b76-becc-1538eb3b8388", "schemaName": "safe_schema_1538eb3b"},
	{"datasetId": "af3f7428-9004-4b76-becc-1538eb3b8388", "schemaName": "x') OR (1=1"},
]} if {
	endswith(req.url, "/schemas")
}

test_unsafe_schema_name_never_reaches_filter_expression if {
	result := row_filters.result with data.backends.trino as {"data_permissions": ["DATASET_PAYLOAD_READ"]}
		with http.send as mock_send_tenant_reader_with_unsafe_schema
		with data.config as mock_http.mock_config
		with input as {
			"context": {"identity": {"user": "0b1c2d3e-4f50-4a6b-8c7d-9e0f1a2b3c4d"}},
			"action": {"resource": {"table": {"catalogName": "geodata", "schemaName": "information_schema", "tableName": "schemata"}}},
		}
	result == [{"expression": "catalog_name = 'geodata' AND schema_name IN ('safe_schema_1538eb3b')"}]
}

# =============================================================================
# SCHEMA LISTINGS FOR READERS ON DATASET AND DATA POOL LEVEL
# =============================================================================

_listing_request(catalog, table) := {
	"context": {"identity": {"user": "0b1c2d3e-4f50-4a6b-8c7d-9e0f1a2b3c4d"}},
	"action": {"resource": {"table": {"catalogName": catalog, "schemaName": "information_schema", "tableName": table}}},
}

_dataset_attributes := {"status_code": 200, "body": {
	"datasetId": _dataset_id,
	"schemaName": _dataset_schema,
	"poolId": "pool-1",
	"openDataAccess": false,
	"available": true,
}}

mock_send_dataset_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", _dataset_id)} if {
	contains(req.url, "user-context")
}

mock_send_dataset_reader(req) := _dataset_attributes if {
	endswith(req.url, concat("/", ["dataset-pool", _dataset_id]))
}

mock_send_pool_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_pool_reader(req) := {"status_code": 200, "body": {"datasetIds": [_dataset_id]}} if {
	endswith(req.url, "/dataset-pool/datasets")
	req.body.poolIds == {"pool-1"}
}

mock_send_pool_reader(req) := _dataset_attributes if {
	endswith(req.url, concat("/", ["dataset-pool", _dataset_id]))
}

mock_send_tenant_reader_without_schemas(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

mock_send_tenant_reader_without_schemas(req) := {"status_code": 200, "body": []} if {
	endswith(req.url, "/schemas")
}

test_dataset_reader_lists_only_the_schema_of_the_dataset if {
	every catalog in {"geodata", "sensordata"} {
		result := row_filters.result with data.backends.trino as _enforced_data
			with http.send as mock_send_dataset_reader
			with data.config as mock_http.mock_config
			with input as _listing_request(catalog, "schemata")
		result == [{"expression": concat("", ["catalog_name = '", catalog, "' AND schema_name IN ('", _dataset_schema, "')"])}]
	}
}

test_pool_reader_lists_the_schemas_of_the_pool if {
	every catalog in {"geodata", "sensordata"} {
		result := row_filters.result with data.backends.trino as _enforced_data
			with http.send as mock_send_pool_reader
			with data.config as mock_http.mock_config
			with input as _listing_request(catalog, "tables")
		result == [{"expression": concat("", ["table_catalog = '", catalog, "' AND table_schema IN ('", _dataset_schema, "')"])}]
	}
}

test_reader_without_datasets_lists_nothing if {
	every catalog in {"geodata", "sensordata"} {
		result := row_filters.result with data.backends.trino as _enforced_data
			with http.send as mock_send_no_permissions
			with data.config as mock_http.mock_config
			with input as _listing_request(catalog, "schemata")
		result == [{"expression": "false"}]
	}
}

# A tenant-wide reader sees no schema when CORE has none, in both catalogs.
test_tenant_reader_without_dataset_schemas_lists_nothing if {
	every catalog in {"geodata", "sensordata"} {
		result := row_filters.result with data.backends.trino as _enforced_data
			with http.send as mock_send_tenant_reader_without_schemas
			with data.config as mock_http.mock_config
			with input as _listing_request(catalog, "schemata")
		result == [{"expression": "false"}]
	}
}

# =============================================================================
# LOCAL-ADMIN BYPASS (review finding F-03): metadata only, no rows
# =============================================================================

_local_admin := "civitas-config-adapter"

_bypass_request(catalog, schema, table) := {
	"context": {"identity": {"user": _local_admin}},
	"action": {
		"operation": "SelectFromColumns",
		"resource": {"table": {"catalogName": catalog, "schemaName": schema, "tableName": table}},
	},
}

# The dataset is open and available, so every other caller would read its rows.
mock_send_bypass(req) := _schema_lookup if {
	endswith(req.url, concat("", ["/schema/", _dataset_schema]))
}

mock_send_bypass(req) := {"status_code": 200, "body": [{"datasetId": _dataset_id, "schemaName": _dataset_schema}]} if {
	endswith(req.url, "/schemas")
}

mock_send_bypass(req) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": true, "available": true}} if {
	endswith(req.url, concat("/", ["dataset-pool", _dataset_id]))
}

test_local_admin_gets_no_rows_of_a_dataset_table if {
	every catalog in {"geodata", "sensordata"} {
		row_filters.result == [{"expression": "false"}] with data.backends.trino as _enforced_data
			with http.send as mock_send_bypass
			with data.config as mock_http.mock_config
			with input as _bypass_request(catalog, _dataset_schema, "observations_scoped")
	}
}

test_local_admin_gets_no_rows_in_allow_all_mode if {
	row_filters.result == [{"expression": "false"}] with data.backends.trino as _allow_all_data
		with http.send as mock_send_bypass
		with data.config as mock_http.mock_config
		with input as _bypass_request("sensordata", _dataset_schema, "observations_scoped")
}

test_other_caller_reads_rows_of_the_same_open_dataset if {
	row_filters.result == [{"expression": "true"}] with data.backends.trino as _enforced_data
		with http.send as mock_send_bypass
		with data.config as mock_http.mock_config
		with input as dataset_table_request("")
}

# The comments of the Dataset tables only, no comment of another schema.
test_local_admin_reads_table_comments_of_dataset_schemas_only if {
	row_filters.result == [{"expression": concat("", [
		"(catalog_name = 'geodata' AND schema_name IN ('", _dataset_schema, "')) OR ",
		"(catalog_name = 'sensordata' AND schema_name IN ('", _dataset_schema, "'))",
	])}] with data.backends.trino as _enforced_data
		with http.send as mock_send_bypass
		with data.config as mock_http.mock_config
		with input as _bypass_request("system", "metadata", "table_comments")
}

# The listings show the Dataset schemas only, no other schema (for example public or pgconfig).
test_local_admin_lists_only_dataset_schemas if {
	every catalog in {"geodata", "sensordata"} {
		row_filters.result == [{"expression": concat("", ["catalog_name = '", catalog, "' AND schema_name IN ('", _dataset_schema, "')"])}] with data.backends.trino as _enforced_data
			with http.send as mock_send_bypass
			with data.config as mock_http.mock_config
			with input as _bypass_request(catalog, "information_schema", "schemata")
		every table in {"tables", "columns"} {
			row_filters.result == [{"expression": concat("", ["table_catalog = '", catalog, "' AND table_schema IN ('", _dataset_schema, "')"])}] with data.backends.trino as _enforced_data
				with http.send as mock_send_bypass
				with data.config as mock_http.mock_config
				with input as _bypass_request(catalog, "information_schema", table)
		}
	}
}

# =============================================================================
# TABLE COMMENTS (review finding F-34)
# =============================================================================

_table_comments_schema := "table_schema_daten_1a2b3c4d"

mock_send_table_comments_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

mock_send_table_comments_reader(req) := {"status_code": 200, "body": [{"datasetId": _dataset_id, "schemaName": _table_comments_schema}]} if {
	endswith(req.url, "/schemas")
}

# A schema name that contains "table_schema" or "table_catalog" stays unchanged.
test_table_comments_filter_keeps_schema_names if {
	result := row_filters.result with data.backends.trino as _enforced_data
		with http.send as mock_send_table_comments_reader
		with data.config as mock_http.mock_config
		with input as _listing_request("system", "table_comments")
		with input.action.resource.table.schemaName as "metadata"
	result == [{"expression": concat("", [
		"(catalog_name = 'geodata' AND schema_name IN ('", _table_comments_schema, "')) OR ",
		"(catalog_name = 'sensordata' AND schema_name IN ('", _table_comments_schema, "'))",
	])}]
}

test_table_comments_filter_without_readable_schema_shows_nothing if {
	result := row_filters.result with data.backends.trino as _enforced_data
		with http.send as mock_send_no_permissions
		with data.config as mock_http.mock_config
		with input as _listing_request("system", "table_comments")
		with input.action.resource.table.schemaName as "metadata"
	result == [{"expression": "(false) OR (false)"}]
}

test_table_comments_filter_is_true_in_allow_all_mode if {
	row_filters.result == [{"expression": "true"}] with data.backends.trino as _allow_all_data
		with input as _listing_request("system", "table_comments")
		with input.action.resource.table.schemaName as "metadata"
}

# =============================================================================
# ALLOW-ALL LISTINGS AND GEODATA DATASET TABLES (review finding F-09)
# =============================================================================

test_allow_all_shows_all_geodata_listings if {
	every table in {"schemata", "tables", "columns"} {
		row_filters.result == [{"expression": "true"}] with data.backends.trino as _allow_all_data
			with input as _listing_request("geodata", table)
	}
}

# The column listing uses the same filter as the table listing.
test_dataset_reader_column_listing_shows_only_the_schema_of_the_dataset if {
	every catalog in {"geodata", "sensordata"} {
		result := row_filters.result with data.backends.trino as _enforced_data
			with http.send as mock_send_dataset_reader
			with data.config as mock_http.mock_config
			with input as _listing_request(catalog, "columns")
		result == [{"expression": concat("", ["table_catalog = '", catalog, "' AND table_schema IN ('", _dataset_schema, "')"])}]
	}
}

# A reader of a PostGIS Dataset gets no row filter: trino.rego already decides on the whole table.
test_geodata_dataset_table_has_no_row_filter_for_reader if {
	row_filters.result == [] with data.backends.trino as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as dataset_table_request("u1")
		with input.action.resource.table.catalogName as "geodata"
}
