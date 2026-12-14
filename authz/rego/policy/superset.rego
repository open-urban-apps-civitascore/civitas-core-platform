# CIVITAS CORE AuthZ - Superset Entry Point
# The Superset security manager (civitas_security.py) queries these rules:
#   - dashboard_users            OAuth login: may the caller use Superset at all?
#   - user_groups                OAuth login: CORE groups to mirror into FAB groups
#   - allowed_geodata_schemas    schema_access permission names for the caller
#   - can_access_schema          dataset schema access (incl. anonymous open data)
#   - can_access_datasource      dataset access (incl. anonymous open data)
#   - can_read_core_dashboard    live dashboard read check (is_viewer)
#   - can_edit_core_dashboard    live dashboard edit check (is_editor)
#   - can_view_public_dashboard  anonymous access to a published public dashboard
#
# Fail-secure design: when the AuthZ Repository is unreachable or the caller's
# sub has no valid user context, user_context stays undefined, so every
# has_permission()/has_tenant_permission() branch below simply fails to match —
# no explicit "deny" branch is needed for that case.
package civitas.superset

import rego.v1

import data.civitas.authz.dashboard_dataset_fetcher
import data.civitas.authz.dataset_permission
import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.user_context_fetcher

# =============================================================================
# BACKEND ENABLEMENT SWITCH
# =============================================================================
# backends-allowall data (data_permissions == null) → allow every read.
# real backends data (data_permissions is a concrete array) → real permission
# checks below apply.
# missing/unmounted backend data → deny (fail-secure).
default _allow_all := false

_allow_all if {
	is_null(data.backends.superset.data_permissions)
}

# =============================================================================
# USER CONTEXT
# =============================================================================
# Superset already resolves the caller to a Keycloak sub (civitas_security.py's
# get_oauth_user_info maps username -> sub) and sends it as input.user, so there
# is no X-Userinfo header to decode here — call fetch_context directly with it.
# fetch_context validates the identifier before it is used in a URL.
user_context := user_context_fetcher.fetch_context(input.user) if {
	input.user
	user_context_fetcher.fetch_context(input.user).userId != null
}

# The DATA permission checks are shared with the Trino policy (dataset_permission.rego).
has_tenant_permission(permission) if {
	dataset_permission.has_tenant_permission(user_context, permission)
}

# Parameterized by an explicit dataset_id, so callers that resolve the dataset id some other way
# (e.g. the dashboard rules, via dashboard_dataset_fetcher) reuse the same permission logic.
# has_permission(permission) below is the input.civitasDatasetId-reading convenience wrapper.
has_permission_for(permission, dataset_id) if {
	dataset_permission.has_permission(user_context, permission, dataset_id)
}

has_permission(permission) if {
	has_permission_for(permission, input.civitasDatasetId)
}

# =============================================================================
# SCHEMA ACCESS (SupersetSecurityManager.user_view_menu_names)
# =============================================================================

default is_tenant_reader := false

is_tenant_reader if {
	_allow_all
}

is_tenant_reader if {
	has_tenant_permission("DATASET_PAYLOAD_READ")
}

# Direct DATASET-scoped grants.
allowed_schemas contains dataset_id if {
	some dataset_id in dataset_permission.scope_ids(user_context, "DATASET_PAYLOAD_READ", "DATASET")
}

# DATAPOOL grants: a grant on a data pool covers every dataset in it that the caller holds
# DATASET_PAYLOAD_READ on. Resolved via ONE batch call for every qualifying pool, not one
# pool_of()-style call per dataset — the caller doesn't know the dataset ids to ask about until
# this resolves them.
_qualifying_datapool_ids := dataset_permission.scope_ids(user_context, "DATASET_PAYLOAD_READ", "DATAPOOL")

allowed_schemas contains dataset_id if {
	count(_qualifying_datapool_ids) > 0
	some dataset_id in dataset_pool_fetcher.datasets_in_pools(_qualifying_datapool_ids)
}

# Superset's FAB permissions need the actual Trino schema name, not the CORE dataset UUID.
# Dataset IDs remain the authorization keys above; CORE supplies the current readable schema.
allowed_geodata_schemas contains schema_name if {
	is_tenant_reader
	some dataset in dataset_pool_fetcher.schemas
	schema_name := dataset.schemaName
	dataset_pool_fetcher.is_valid_schema_name(schema_name)
}

allowed_geodata_schemas contains schema_name if {
	some dataset_id in allowed_schemas
	schema_name := dataset_pool_fetcher.attributes(dataset_id).schemaName
	dataset_pool_fetcher.is_valid_schema_name(schema_name)
}

# Group IDs and names are returned to Superset so it can mirror CORE membership into
# FAB Groups. Superset uses those Groups as native Subjects for editors/viewers; group
# membership itself remains owned by CORE and is reconciled at OAuth login.
user_groups := {"groups": groups} if {
	user_context.userId != null
	groups := [result |
		some i
		core_group := user_context.groups[i]
		core_group.id != null
		core_group.name != null
		result := {"id": core_group.id, "name": core_group.name}
	]
}

# =============================================================================
# DASHBOARD ACCESS
# =============================================================================
# Dashboard rights are dedicated DATA permissions, independent of dataset editing:
#   DATASET_DASHBOARD_UPDATE → edit the dataset's dashboards (and see drafts)
#   DATASET_DASHBOARD_READ   → view the dataset's published dashboards
# Chart data is still gated separately by DATASET_PAYLOAD_READ (or open data) in Trino.
_dashboard_permissions := {"DATASET_DASHBOARD_READ", "DATASET_DASHBOARD_UPDATE"}

# Dashboard access is a CORE-derived entitlement, independent of whether a dashboard
# already exists. Superset maps it to its interactive role at OAuth login.
default dashboard_users := false

dashboard_users if {
	some group in user_context.groups
	some a in group.assignments
	a.scopeType in {"TENANT", "DATAPOOL", "DATASET"}
	some permission in _dashboard_permissions
	permission in a.permissions
}

# The platform's own Dashboard.dataSet relationship is the system of record for which dataset a
# Superset dashboard belongs to — never a copy stored in Superset metadata.
resolved_dashboard_dataset_id := dashboard_dataset_fetcher.civitas_dataset_id_of(_external_dashboard_id)

_external_dashboard_id := sprintf("%v", [input.externalDashboardId]) if {
	not is_null(input.externalDashboardId)
	input.externalDashboardId != ""
}

# A Superset Subject alone must never turn a private CORE dashboard public, and a draft must
# never be visible anonymously. The security manager must send the dashboard's published state;
# a missing flag denies (fail-secure). CORE owns publication, so CORE must publish the dashboard
# too: Superset's flag can still be true while the sync of a withdrawal is pending or failed.
default can_view_public_dashboard := false

can_view_public_dashboard if {
	input.published == true
	dashboard_dataset_fetcher.released_in_core(_external_dashboard_id)
	dataset_pool_fetcher.is_open_and_available(resolved_dashboard_dataset_id)
}

default can_edit_core_dashboard := false

can_edit_core_dashboard if {
	has_permission_for("DATASET_DASHBOARD_UPDATE", resolved_dashboard_dataset_id)
}

# Write implies read, published or not, since an editor needs to see drafts. A plain reader only
# sees dashboards that both CORE and Superset publish (see can_view_public_dashboard).
default can_read_core_dashboard := false

can_read_core_dashboard if {
	can_edit_core_dashboard
}

can_read_core_dashboard if {
	input.published == true
	dashboard_dataset_fetcher.released_in_core(_external_dashboard_id)
	has_permission_for("DATASET_DASHBOARD_READ", resolved_dashboard_dataset_id)
}

# =============================================================================
# RESOURCE ACCESS
# =============================================================================

default can_access_schema := false

can_access_schema if {
	_allow_all
}

can_access_schema if {
	has_permission("DATASET_PAYLOAD_READ")
}

# Open-data bypass: keyed only on the dataset's own flag, not on caller identity, so this
# uniformly covers an authenticated user with no explicit grant AND a genuinely anonymous caller
# (civitas_security.py's can_access_schema/can_access_datasource pass civitasDatasetId either way).
can_access_schema if {
	input.civitasDatasetId
	dataset_pool_fetcher.is_open_and_available(input.civitasDatasetId)
}

default can_access_datasource := false

can_access_datasource if {
	_allow_all
}

can_access_datasource if {
	has_permission("DATASET_PAYLOAD_READ")
}

# Open-data bypass — see the matching comment on can_access_schema above.
can_access_datasource if {
	input.civitasDatasetId
	dataset_pool_fetcher.is_open_and_available(input.civitasDatasetId)
}
