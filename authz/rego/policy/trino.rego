# CIVITAS CORE AuthZ - Trino Entry Point
# Evaluates Trino system access control requests.
#
# Trino is configured with:
#   access-control.name=opa
#   opa.policy.uri=http://civitas-opa:8181/v1/data/civitas/trino/allow
#
# Trino calls this single endpoint for every action, with the operation named
# in input.action.operation and the input.context.identity.user already
# resolved to the effective (post-impersonation) identity — see
# CivitasSupersetSecurityManager, which sets X-Trino-User to the Keycloak sub,
# not a display username, for exactly this reason (Superset's Trino connection
# has impersonate_user=True; the config adapter creates it, see
# SupersetResourceClient.ensureTrinoDatabase).
#
# Direct (non-Superset) access: Trino's OAuth2 login must use principal-field=sub, so a human
# principal is always the Keycloak subject and resolves via user_context_fetcher like the
# Superset path. Service principals (trusted_impersonators, local_admin_user) are fixed names that
# are never UUID-shaped, so a human can never present one (see is_service_principal_name).
#
# The resource shapes below (e.g. action.resource.table.schemaName) follow the Trino OPA
# access-control plugin contract. They worked against a live Trino in a local test of the full
# stack on 2026-12-01 (dashboards with PostGIS and FROST data, real users). An automatic e2e
# proof is open: https://gitlab.com/civitas-connect/civitas-core/civitas-core-v2/civitas-core-platform/-/issues/2780
# start-trino.sh sets opa.log-requests=true, so civitas-opa's logs show the raw request body.
#
# ALLOW-ALL MODE: as with superset.rego, access is additionally gated on which
# backend data is mounted at data.backends.trino (see generate-allowall.sh and
# OPA_DATA_DIR in docker-compose.authz.yml):
#   - backends-allowall data (data_permissions == null) → allow every request.
#   - real backends data (data_permissions is a concrete array) → real checks
#     below apply.
#   - missing/unmounted backend data → deny (fail-secure).
package civitas.trino

import rego.v1

import data.civitas.authz.dataset_permission
import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.user_context_fetcher

# =============================================================================
# BACKEND ENABLEMENT SWITCH
# =============================================================================
default _allow_all := false

_allow_all if {
	is_null(data.backends.trino.data_permissions)
}

# =============================================================================
# TRUSTED IMPERSONATORS
# =============================================================================
# Service accounts allowed to impersonate any resolvable Civitas user via
# Trino's ImpersonateUser check. Today only Superset's own Trino connection
# user (TRINO_SUPERSET_SERVICE_USER in dev-environment/trino/.env).
# Configurable so a deployment can add/rename accounts without a policy
# change — see user_context_fetcher.rego for the same data.config.* pattern.
default trusted_impersonators := {"superset_trino"}

trusted_impersonators := {u |
	some u in data.config.trino_impersonator_users
	is_service_principal_name(u)
} if {
	data.config.trino_impersonator_users
}

# Service principals are fixed technical names. Human principals are Keycloak subjects
# (Trino's OAuth2 principal-field must be "sub"), which are UUIDs. A service name that looks like
# a UUID could collide with a real user, so it is never accepted as a service principal — and a
# human can never present a service name, because their principal is always their subject.
_uuid_pattern := `^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$`

is_service_principal_name(name) if {
	is_string(name)
	name != ""
	not regex.match(_uuid_pattern, lower(name))
}

is_trusted_impersonator if {
	is_service_principal_name(input.context.identity.user)
	input.context.identity.user in trusted_impersonators
}

# =============================================================================
# LOCAL SERVICE IDENTITY BYPASS (config-adapter's Trino principal)
# =============================================================================
# The config-adapter saga provisions every dataset itself (schema/table creation, then Superset
# dataset registration), so its Trino principal must be able to introspect the dataset before an
# end-user permission grant can exist. This is a Trino data-plane exception only; Superset
# dashboard/chart access is now managed through native Subjects.
# This identity is a Superset-local account, not a real Keycloak-backed Civitas user, so it can
# never resolve via user_context_fetcher/is_authenticated the normal way — it needs its own
# explicit bypass, exactly like trusted_impersonators.
# The bypass reads metadata only, and only in the catalogs geodata and sensordata. It may run a
# SELECT on a Dataset table, because Superset runs the SQL of a virtual (FROST) dataset with a
# LIMIT to find its columns, but the row filter of trino_row_filters.rego gives it no rows.
# An operator disables the bypass with trino_local_admin_user = "" in the OPA config.
default local_admin_user := "civitas-config-adapter"

local_admin_user := data.config.trino_local_admin_user if {
	data.config.trino_local_admin_user
}

is_local_admin if {
	is_service_principal_name(local_admin_user)
	not local_admin_user in trusted_impersonators
	input.context.identity.user == local_admin_user
}

# =============================================================================
# USER CONTEXT (effective, post-impersonation identity)
# =============================================================================
# Mirrors superset.rego: Trino has already resolved the caller to a Keycloak
# sub, so no X-Userinfo header to decode — call fetch_context directly, as
# user_context_fetcher.rego's own comment anticipates for the Trino path.
user_context := user_context_fetcher.fetch_context(input.context.identity.user) if {
	input.context.identity.user
	user_context_fetcher.fetch_context(input.context.identity.user).userId != null
}

default is_authenticated := false

is_authenticated if {
	user_context.userId != null
}

# CORE payload-read permissions for the dataset schemas.
has_tenant_permission(permission) if {
	dataset_permission.has_tenant_permission(user_context, permission)
}

has_permission(permission, dataset_id) if {
	dataset_permission.has_permission(user_context, permission, dataset_id)
}

# =============================================================================
# SCHEMA/TABLE RESOURCE RESOLUTION
# =============================================================================
# The schema and catalog names are both required. A schema name alone is not
# an access boundary because catalogs may contain the same schema names.
# FilterSchemas/ShowCreateSchema use action.resource.schema.
resource_schema_name := input.action.resource.schema.schemaName if {
	input.action.resource.schema.schemaName
}

# FilterTables/SelectFromColumns/ShowColumns/ShowCreateTable shape:
# action.resource.table.schemaName.
resource_schema_name := input.action.resource.table.schemaName if {
	input.action.resource.table.schemaName
}

resource_catalog_name := input.action.resource.schema.catalogName if {
	input.action.resource.schema.catalogName
}

resource_catalog_name := input.action.resource.table.catalogName if {
	input.action.resource.table.catalogName
}

resource_catalog_name := input.action.resource.catalog.name if {
	input.action.resource.catalog.name
}

# One lookup gives the dataset of the schema and all its authorization attributes.
resolved_attributes := dataset_pool_fetcher.attributes_for_schema(resource_schema_name) if {
	resource_catalog_name in {"sensordata", "geodata"}
	resource_schema_name
}

resolved_dataset_id := resolved_attributes.datasetId

is_geodata_dataset_schema if {
	resource_catalog_name == "geodata"
	resolved_dataset_id
	resource_schema_name == resolved_attributes.schemaName
}

is_frost_dataset_schema if {
	resource_catalog_name == "sensordata"
	resolved_dataset_id
	resource_schema_name == resolved_attributes.schemaName
}

can_read_resolved_dataset if {
	dataset_permission.has_permission_on(user_context, "DATASET_PAYLOAD_READ", resolved_attributes)
}

resolved_dataset_open_and_available if {
	resolved_attributes.openDataAccess == true
	resolved_attributes.available == true
}

is_geodata_metadata_table if {
	input.action.resource.table.catalogName == "geodata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName in {"schemata", "tables", "columns"}
}

# The Trino SQLAlchemy dialect reads comments from system.metadata.table_comments
# while reflecting a dataset. Keep access to that system table separate from
# ordinary system-catalog data and row-filter its results below.
is_table_comments_metadata_table if {
	input.action.resource.table.catalogName == "system"
	input.action.resource.table.schemaName == "metadata"
	input.action.resource.table.tableName == "table_comments"
}

# Superset discovers schemas by querying Trino's information_schema. The row
# filter restricts FROST and geodata metadata to the caller's readable dataset schemas.
is_frost_schema_metadata_table if {
	input.action.resource.table.catalogName == "sensordata"
	input.action.resource.table.schemaName == "information_schema"
	input.action.resource.table.tableName in {"schemata", "tables", "columns"}
}

# =============================================================================
# ACTION DISPATCH
# =============================================================================
default allow := false

allow if {
	_allow_all
}

# ImpersonateUser: resource.user.user is the target identity Superset asks to
# impersonate (the Keycloak sub). Allowed only from a trusted service account,
# and only for a sub that resolves to a real Civitas user — an unresolvable
# target (never logged in, no AuthZ Repository record) is refused rather than
# silently impersonated with no permissions.
allow if {
	input.action.operation == "ImpersonateUser"
	is_trusted_impersonator
	target_user := input.action.resource.user.user
	not target_user in trusted_impersonators
	target_user != local_admin_user
	user_context_fetcher.fetch_context(target_user).userId != null
}

# The local-admin identity impersonating itself needs no AuthZ Repository record — see
# is_local_admin's comment above; it is never a real Civitas user.
allow if {
	input.action.operation == "ImpersonateUser"
	is_trusted_impersonator
	is_service_principal_name(local_admin_user)
	input.action.resource.user.user == local_admin_user
}

# Catalog/query-level actions carry no dataset-scoped resource of their own —
# authentication is the only thing to check; the schema/table actions below
# are what actually gate dataset visibility.
allow if {
	input.action.operation in {"ExecuteQuery", "ShowSchemas"}
	is_authenticated
}

allow if {
	input.action.operation == "FilterCatalogs"
	is_authenticated
}

allow if {
	input.action.operation == "AccessCatalog"
	is_authenticated
	resource_catalog_name in {"sensordata", "geodata"}
}

# Superset's Trino dialect needs the system catalog only to read filtered
# table comments during dataset reflection. Other system tables remain denied.
allow if {
	input.action.operation == "AccessCatalog"
	is_authenticated
	resource_catalog_name == "system"
}

# Both Trino catalogs use a schema per CORE dataset. Access to a catalog does not
# grant access to its dataset schemas; each schema needs its CORE payload-read right.
allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	is_authenticated
	is_geodata_dataset_schema
	can_read_resolved_dataset
}

allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	resolved_dataset_id
	is_geodata_dataset_schema
	resolved_dataset_open_and_available
}

allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	is_authenticated
	is_frost_dataset_schema
	can_read_resolved_dataset
}

allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	is_frost_dataset_schema
	resolved_dataset_open_and_available
}

# Superset reads geodata schema metadata to populate its schema picker. The
# separate row-filter policy returns only dataset schemas the caller can read.
allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	is_authenticated
	resource_catalog_name == "geodata"
	resource_schema_name == "information_schema"
}

# A genuinely anonymous Superset session never reaches the ImpersonateUser check above —
# civitas_security.py's own get_username() returns None for it, so Superset's Trino engine
# spec skips impersonation entirely and the query runs under the raw connection principal,
# superset_trino. trusted_impersonators is reused here for a second, distinct purpose: not
# just "who may impersonate someone else" but "which service accounts may run these specific
# coarse, non-data-exposing actions on their own (non-impersonated) behalf." Real dataset
# visibility stays independently gated below regardless of this branch.
allow if {
	input.action.operation in {"ExecuteQuery", "ShowSchemas"}
	is_trusted_impersonator
}

allow if {
	input.action.operation == "FilterCatalogs"
	is_trusted_impersonator
}

allow if {
	input.action.operation == "AccessCatalog"
	is_trusted_impersonator
	resource_catalog_name in {"sensordata", "geodata"}
}

# Once impersonated as the local-admin identity, the same coarse actions must keep working —
# is_authenticated is unreachable for it (see is_local_admin's comment above). Catalog actions
# are limited to the two CORE catalogs.
allow if {
	input.action.operation == "ExecuteQuery"
	is_local_admin
}

allow if {
	input.action.operation in {"AccessCatalog", "FilterCatalogs", "ShowSchemas"}
	is_local_admin
	resource_catalog_name in {"sensordata", "geodata"}
}

# Superset reads system.metadata.table_comments when it registers a Dataset table (see
# is_table_comments_metadata_table). The bypass may reach the system catalog for that table only;
# the row filter limits its rows to the Dataset schemas.
allow if {
	input.action.operation in {"AccessCatalog", "FilterCatalogs"}
	is_local_admin
	resource_catalog_name == "system"
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns"}
	is_local_admin
	is_table_comments_metadata_table
}

# Table actions resolve the dataset through the static name that CORE stores for it.
# Metadata of a dataset schema stays visible to a reader also while the dataset is not
# available, so that its dashboards can still be configured. Reading the data
# (SelectFromColumns) needs an available dataset, for every caller. The local-admin identity
# (below) is the only exception, and its row filter gives it no rows.
_table_metadata_operations := {"FilterColumns", "FilterTables", "ShowColumns", "ShowCreateTable", "ShowTables"}

can_read_resolved_payload if {
	can_read_resolved_dataset
	resolved_attributes.available == true
}

allow if {
	input.action.operation in _table_metadata_operations
	is_authenticated
	is_frost_dataset_schema
	can_read_resolved_dataset
}

allow if {
	input.action.operation == "SelectFromColumns"
	is_authenticated
	is_frost_dataset_schema
	can_read_resolved_payload
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowCreateTable", "ShowTables"}
	is_frost_dataset_schema
	resolved_dataset_open_and_available
}

allow if {
	input.action.operation in _table_metadata_operations
	is_authenticated
	is_geodata_dataset_schema
	can_read_resolved_dataset
}

allow if {
	input.action.operation == "SelectFromColumns"
	is_authenticated
	is_geodata_dataset_schema
	can_read_resolved_payload
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowCreateTable", "ShowTables"}
	resolved_dataset_id
	is_geodata_dataset_schema
	resolved_dataset_open_and_available
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"}
	is_authenticated
	is_geodata_metadata_table
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"}
	is_authenticated
	is_table_comments_metadata_table
}

# Superset's schema picker reads information_schema.schemata. Keep the grant
# limited to that metadata table; the row-filter endpoint only returns readable dataset schemas.
allow if {
	input.action.operation == "SelectFromColumns"
	is_authenticated
	is_frost_schema_metadata_table
}

# The local-admin identity skips the permission check on the Dataset schemas of the two CORE
# catalogs and on their information_schema — see is_local_admin's comment above for why the
# config-adapter saga can't go through the normal permission path. Its SELECT on a Dataset table
# gets the row filter "false", so it reads columns but no rows.
_is_local_admin_dataset_schema if {
	is_local_admin
	is_geodata_dataset_schema
}

_is_local_admin_dataset_schema if {
	is_local_admin
	is_frost_dataset_schema
}

allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema", "SelectFromColumns"}
	_is_local_admin_dataset_schema
}

allow if {
	input.action.operation in _table_metadata_operations
	_is_local_admin_dataset_schema
}

allow if {
	input.action.operation in {"FilterSchemas", "ShowCreateSchema"}
	is_local_admin
	resource_catalog_name in {"sensordata", "geodata"}
	resource_schema_name == "information_schema"
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"}
	is_local_admin
	is_geodata_metadata_table
}

allow if {
	input.action.operation in {"FilterColumns", "FilterTables", "SelectFromColumns", "ShowColumns", "ShowTables"}
	is_local_admin
	is_frost_schema_metadata_table
}
