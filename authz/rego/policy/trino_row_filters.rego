# CIVITAS CORE AuthZ - Trino Row-Filter Entry Point
#
# Trino is configured with a SEPARATE endpoint from the base allow/deny policy:
#   opa.policy.row-filters-uri=http://civitas-opa:8181/v1/data/civitas/trino/row_filters/result
#
# Trino's OPA plugin uses `opa.policy.row-filters-uri` and returns the
# {"result": [{"expression": "..."}]} response shape. The resource fields consumed here match
# the OPA request contract used by trino.rego's base allow policy.
#
# Why this policy exists, separate from trino.rego's table/schema-level allow check:
# PostGIS datasets each get their own schema. FROST uses dataset-specific schemas that contain
# PostgreSQL views filtered to one FROST project. Trino still needs row filters for information_schema
# so it lists only the CORE dataset schemas the caller can read. The shared frost_scoped source
# views are denied to the Trino reader role.
package civitas.trino.row_filters

import rego.v1

import data.civitas.authz.dataset_permission
import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.user_context_fetcher
import data.civitas.trino

# =============================================================================
# BACKEND ENABLEMENT SWITCH
# =============================================================================
# Mirrors trino.rego: allow-all mode (dev/test) means no restriction at all, not just "everything
# passes the base allow check" — a row filter of "true" is the row-filter equivalent of _allow_all.
default _allow_all := false

_allow_all if {
	is_null(data.backends.trino.data_permissions)
}

# =============================================================================
# USER CONTEXT (effective, post-impersonation identity)
# =============================================================================
# Mirrors trino.rego: Trino has already resolved the caller to a Keycloak sub, so no X-Userinfo
# header to decode here.
user_context := user_context_fetcher.fetch_context(input.context.identity.user) if {
	input.context.identity.user
	user_context_fetcher.fetch_context(input.context.identity.user).userId != null
}

# The config-adapter must find a newly provisioned PostGIS table before the
# dataset has end-user DATASET_PAYLOAD_READ assignments. Keep this exception
# limited to the internal Superset automation identity (same definition as trino.rego).
# It sees the metadata of every Dataset schema, but no rows of a Dataset table.
is_local_admin if {
	trino.is_local_admin
}

has_tenant_permission(permission) if {
	dataset_permission.has_tenant_permission(user_context, permission)
}

# =============================================================================
# TABLE CLASSIFICATION
# =============================================================================
# Dataset tables are gated by their dataset schemas in trino.rego. The information_schema listings
# need row filters to avoid disclosing other dataset schemas.
_is_frost_scoped_table if {
	input.action.resource.table.schemaName == "frost_scoped"
}

# Superset's schema picker queries information_schema.schemata directly. This
# metadata table is not covered by the normal FROST project row filter, so
# expose only the schema that the CORE connection is meant to show.
_is_frost_schema_listing if {
	input.action.resource.table.catalogName == "sensordata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "schemata"
}

_is_frost_table_listing if {
	input.action.resource.table.catalogName == "sensordata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "tables"
}

_is_frost_column_listing if {
	input.action.resource.table.catalogName == "sensordata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "columns"
}

_is_geodata_schema_listing if {
	input.action.resource.table.catalogName == "geodata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "schemata"
}

_is_geodata_table_listing if {
	input.action.resource.table.catalogName == "geodata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "tables"
}

_is_geodata_column_listing if {
	input.action.resource.table.catalogName == "geodata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName == "columns"
}

_is_table_comments_metadata if {
	input.action.resource.table.catalogName == "system"
	input.action.resource.table.schemaName == "metadata"
	input.action.resource.table.tableName == "table_comments"
}

# =============================================================================
# DATASET SCHEMAS VISIBLE TO AN AUTHENTICATED USER
# =============================================================================
# Schema names are embedded as SQL string literals in the filter expressions below. Every set
# therefore only admits names matching DatasetSchemaNames' alphabet ([a-z0-9_]); anything else is
# dropped, which can only hide a schema, never widen a filter.

_candidate_dataset_ids contains dataset_id if {
	some dataset_id in dataset_permission.scope_ids(user_context, "DATASET_PAYLOAD_READ", "DATASET")
}

_qualifying_pool_ids := dataset_permission.scope_ids(user_context, "DATASET_PAYLOAD_READ", "DATAPOOL")

_candidate_dataset_ids contains dataset_id if {
	count(_qualifying_pool_ids) > 0
	some dataset_id in dataset_pool_fetcher.datasets_in_pools(_qualifying_pool_ids)
}

# Both catalogs use the same schema name for a dataset: its static name.
_readable_schemas contains schema_name if {
	some dataset_id in _candidate_dataset_ids
	schema_name := dataset_pool_fetcher.attributes(dataset_id).schemaName
	dataset_pool_fetcher.is_valid_schema_name(schema_name)
}

_all_schemas contains schema_name if {
	some dataset in dataset_pool_fetcher.schemas
	schema_name := dataset.schemaName
	dataset_pool_fetcher.is_valid_schema_name(schema_name)
}

# A tenant-wide reader and the local-admin identity see every dataset schema, other readers see
# the schemas of their datasets.
_sees_all_dataset_schemas if {
	has_tenant_permission("DATASET_PAYLOAD_READ")
}

_sees_all_dataset_schemas if {
	is_local_admin
}

_visible_schemas := _all_schemas if {
	_sees_all_dataset_schemas
} else := _readable_schemas

# The listing filter for one catalog. Without a visible schema it shows nothing.
_listing_filter(catalog_column, catalog, schema_column) := expr if {
	count(_visible_schemas) > 0
	quoted := [concat("", ["'", schema_name, "'"]) | some schema_name in _visible_schemas]
	expr := concat("", [catalog_column, " = '", catalog, "' AND ", schema_column, " IN (", concat(", ", quoted), ")"])
} else := "false"

_geodata_schema_listing_filter := _listing_filter("catalog_name", "geodata", "schema_name")

_geodata_table_listing_filter := _listing_filter("table_catalog", "geodata", "table_schema")

_frost_schema_listing_filter := _listing_filter("catalog_name", "sensordata", "schema_name")

_frost_table_listing_filter := _listing_filter("table_catalog", "sensordata", "table_schema")

_is_frost_dataset_table if {
	input.action.resource.table.catalogName == "sensordata"
	dataset_pool_fetcher.dataset_id_for_schema(input.action.resource.table.schemaName)
}

_frost_dataset_id := dataset_pool_fetcher.dataset_id_for_schema(input.action.resource.table.schemaName) if {
	_is_frost_dataset_table
	dataset_pool_fetcher.dataset_id_for_schema(input.action.resource.table.schemaName)
}

_can_read_frost_dataset if {
	trino.is_authenticated
	trino.has_permission("DATASET_PAYLOAD_READ", _frost_dataset_id)
}

_can_read_frost_dataset if {
	dataset_pool_fetcher.is_open_and_available(_frost_dataset_id)
}

# =============================================================================
# ROW-FILTER RESULT
# =============================================================================
# Per-dataset FROST views are already filtered in PostgreSQL. OPA checks their CORE dataset schema
# directly; the shared source views are denied to Trino's reader identity.
default result := []

# A table in a Dataset schema of one of the two CORE catalogs.
_is_dataset_table if {
	input.action.resource.table.catalogName in {"geodata", "sensordata"}
	dataset_pool_fetcher.dataset_id_for_schema(input.action.resource.table.schemaName)
}

# The local-admin identity may run the SQL of a virtual dataset to find its columns, but it
# never gets a row.
result := [{"expression": "false"}] if {
	is_local_admin
	_is_dataset_table
}

result := [{"expression": "true"}] if {
	_is_frost_scoped_table
	_allow_all
}

result := [{"expression": _frost_schema_listing_filter}] if {
	_is_frost_schema_listing
	not _allow_all
}

result := [{"expression": _frost_table_listing_filter}] if {
	_is_frost_table_listing
	not _allow_all
}

result := [{"expression": _frost_table_listing_filter}] if {
	_is_frost_column_listing
	not _allow_all
}

result := [{"expression": "true"}] if {
	_allow_all
	_is_geodata_schema_listing
}

result := [{"expression": "true"}] if {
	_allow_all
	_is_geodata_table_listing
}

result := [{"expression": "true"}] if {
	_allow_all
	_is_geodata_column_listing
}

result := [{"expression": _geodata_schema_listing_filter}] if {
	_is_geodata_schema_listing
	not _allow_all
}

result := [{"expression": _geodata_table_listing_filter}] if {
	_is_geodata_table_listing
	not _allow_all
}

result := [{"expression": _geodata_table_listing_filter}] if {
	_is_geodata_column_listing
	not _allow_all
}

result := [{"expression": "false"}] if {
	_is_frost_scoped_table
	not _allow_all
}

result := [{"expression": "true"}] if {
	_is_frost_dataset_table
	not is_local_admin
	_can_read_frost_dataset
}

result := [{"expression": "false"}] if {
	_is_frost_dataset_table
	not is_local_admin
	not _can_read_frost_dataset
}

# Trino's SQLAlchemy dialect reads system.metadata.table_comments during table
# reflection. Limit returned rows to the user's readable dataset schemas in
# the two CORE catalogs. Translate the information_schema column names used by
# the existing filters to the names in table_comments.
_table_comments_metadata_filter := concat("", [
	"(", replace(replace(_geodata_table_listing_filter, "table_catalog", "catalog_name"), "table_schema", "schema_name"), ") OR (",
	replace(replace(_frost_table_listing_filter, "table_catalog", "catalog_name"), "table_schema", "schema_name"), ")",
])

result := [{"expression": _table_comments_metadata_filter}] if {
	_is_table_comments_metadata
	not _allow_all
}

result := [{"expression": "true"}] if {
	_is_table_comments_metadata
	_allow_all
}
