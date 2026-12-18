# Tests for superset.rego — Superset dataset/dashboard access-control hooks.
#
# Covers the allow-all/deny-all gate, dataset schema/datasource access, the dashboard
# rules queried by the security manager, and input validation of caller-supplied ids.

package civitas.superset_test

import rego.v1

import data.civitas.superset
import data.test.helpers.mock_http

_allow_all_data := {"data_permissions": null}

_enforced_data := {"data_permissions": ["DATASET_PAYLOAD_READ"]}

mock_public_dashboard(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

mock_public_dashboard(req) := {"status_code": 200, "body": {"openDataAccess": true, "available": true}} if {
	contains(req.url, "dataset-pool")
}

mock_private_dashboard(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

mock_private_dashboard(req) := {"status_code": 200, "body": {"openDataAccess": false}} if {
	contains(req.url, "dataset-pool")
}

mock_unreleased_dashboard(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

mock_unreleased_dashboard(req) := {"status_code": 200, "body": {"openDataAccess": true, "available": false}} if {
	contains(req.url, "dataset-pool")
}

mock_core_dashboard_editor(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_core_dashboard_editor(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

mock_core_dashboard_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_core_dashboard_reader(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

test_core_dashboard_editor_can_edit_and_read_draft if {
	superset.can_edit_core_dashboard with http.send as mock_core_dashboard_editor
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": false}
	superset.can_read_core_dashboard with http.send as mock_core_dashboard_editor
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": false}
}

test_core_dashboard_reader_cannot_edit_or_read_draft if {
	not superset.can_edit_core_dashboard with http.send as mock_core_dashboard_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": false}
	not superset.can_read_core_dashboard with http.send as mock_core_dashboard_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": false}
	superset.can_read_core_dashboard with http.send as mock_core_dashboard_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": true}
}

test_public_dashboard_requires_core_open_data if {
	superset.can_view_public_dashboard with http.send as mock_public_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": true}
	not superset.can_view_public_dashboard with http.send as mock_private_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": true}
	not superset.can_view_public_dashboard with http.send as mock_unreleased_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": true}
}

# A draft must never be visible anonymously, and a caller that does not send the published state
# is denied (fail-secure).
test_public_dashboard_denied_for_draft_or_missing_published_flag if {
	not superset.can_view_public_dashboard with http.send as mock_public_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": false}
	not superset.can_view_public_dashboard with http.send as mock_public_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7"}
}

# Dashboard ids from Superset are numeric. Anything else must never reach the lookup URL.
test_public_dashboard_denied_for_non_numeric_dashboard_id if {
	not superset.can_view_public_dashboard with http.send as mock_public_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "../dataset-pool/ds-1", "published": true}
}

# Integer ids (as sent in JSON) are accepted.
test_public_dashboard_accepts_integer_dashboard_id if {
	superset.can_view_public_dashboard with http.send as mock_public_dashboard
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": 7, "published": true}
}

# Dataset editing alone does not grant dashboard rights.
mock_dataset_editor_only(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_UPDATE", "DATASET_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_dataset_editor_only(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

test_dataset_rights_do_not_grant_dashboard_rights if {
	not superset.can_edit_core_dashboard with http.send as mock_dataset_editor_only
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": true}
	not superset.can_read_core_dashboard with http.send as mock_dataset_editor_only
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": true}
	not superset.dashboard_users with http.send as mock_dataset_editor_only
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

# Caller-controlled identifiers must never alter the AuthZ Repository request path.
mock_record_user_context(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "TENANT", "tenant-1")} if {
	endswith(req.url, "/user-context/u1")
}

mock_record_user_context(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	contains(req.url, "dashboard-dataset")
}

test_user_with_path_characters_is_rejected if {
	not superset.dashboard_users with http.send as mock_record_user_context
		with data.config as mock_http.mock_config
		with input as {"user": "../user-context/u1"}
	not superset.dashboard_users with http.send as mock_record_user_context
		with data.config as mock_http.mock_config
		with input as {"user": ".."}
	superset.dashboard_users with http.send as mock_record_user_context
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

# =============================================================================
# ALLOW-ALL GATE
# =============================================================================

test_tenant_reader_when_allowall if {
	superset.is_tenant_reader with data.backends.superset as _allow_all_data
}

test_not_tenant_reader_when_enforced if {
	not superset.is_tenant_reader with data.backends.superset as _enforced_data
}

# The schemas a user may read through Superset, as the allowed dataset ids and the tenant flag.
_schema_access := {"allowed_schemas": superset.allowed_schemas, "is_tenant_reader": superset.is_tenant_reader}

test_schema_access_result_when_allowall if {
	_schema_access == {"allowed_schemas": set(), "is_tenant_reader": true}
		with data.backends.superset as _allow_all_data
}

test_can_access_schema_when_allowall if {
	superset.can_access_schema with data.backends.superset as _allow_all_data
}

test_can_access_schema_denied_when_enforced if {
	not superset.can_access_schema with data.backends.superset as _enforced_data
}

test_can_access_datasource_when_allowall if {
	superset.can_access_datasource with data.backends.superset as _allow_all_data
}

test_can_edit_core_dashboard_denied_when_enforced if {
	not superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
}

test_can_read_core_dashboard_denied_when_enforced if {
	not superset.can_read_core_dashboard with data.backends.superset as _enforced_data
}

test_denied_when_backend_data_missing if {
	not superset.can_access_schema with data.backends as {}
}

# =============================================================================
# REAL PERMISSION EVALUATION (enforced mode, AuthZ Repository mocked)
# =============================================================================
# CivitasSupersetSecurityManager posts {"user": <sub>, ...} directly — no
# X-Userinfo header to decode — so these mocks only need to answer the
# fetch_context(input.user) and dataset_pool_fetcher.pool_of() http.send calls.

mock_send_dataset_read(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", "ds-1")}

mock_send_tenant_read(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")}

mock_send_dashboard_dataset_read(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "ds-1")}

mock_send_dashboard_pool_update(_) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATAPOOL", "pool-1")}

test_dashboard_users_with_dataset_read if {
	superset.dashboard_users
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
		with http.send as mock_send_dashboard_dataset_read
}

test_dashboard_users_with_pool_update if {
	superset.dashboard_users
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
		with http.send as mock_send_dashboard_pool_update
}

test_dashboard_users_denied_without_dataset_right if {
	not superset.dashboard_users
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
		with http.send as mock_send_dataset_read
}

test_dashboard_users_denied_without_identity if {
	not superset.dashboard_users with input as {}
}

mock_send_dashboard_write(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_write(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

# Same grant as mock_send_dashboard_write (DATASET_DASHBOARD_UPDATE for ds-1), but the dashboard
# itself resolves to a different dataset — for the "denied, wrong dataset" tests.
mock_send_dashboard_write_wrong_dataset(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_write_wrong_dataset(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-2"}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

mock_send_dashboard_read(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_read(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": true}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

# Same grant as mock_send_dashboard_read (DATASET_DASHBOARD_READ for ds-1), but the dashboard
# itself resolves to a different dataset — for the "denied, wrong dataset" test.
mock_send_dashboard_read_wrong_dataset(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_read_wrong_dataset(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-2"}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

mock_send_open_dataset(_) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": true, "available": true}}

mock_send_open_draft_dataset(_) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": true, "available": false}}

mock_send_closed_dataset(_) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": false}}

mock_send_open_data_no_permissions(req) := {"status_code": 200, "body": mock_http.user_no_permissions} if {
	contains(req.url, "user-context")
}

mock_send_open_data_no_permissions(req) := {"status_code": 200, "body": {"poolId": null, "openDataAccess": true, "available": true}} if {
	contains(req.url, "dataset-pool")
}

# DATAPOOL union: two http.send targets mocked by URL, mirroring
# permission_eval_test.rego's test_union_allows_dataset_in_granted_pool.
mock_send_datapool_in_pool(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_in_pool(req) := {"status_code": 200, "body": {"poolId": "pool-1"}} if {
	contains(req.url, "dataset-pool")
}

mock_send_datapool_other_pool(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_other_pool(req) := {"status_code": 200, "body": {"poolId": "pool-2"}} if {
	contains(req.url, "dataset-pool")
}

mock_send_tenant_read_dashboard_write(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

# Tenant-wide grants cover every dataset, so which dataset the dashboard actually resolves to
# doesn't matter for these tests — any value works, mirroring the old direct
# "coreDatasetId": "ds-anything" input.
mock_send_tenant_read_dashboard_write(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-anything"}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

mock_send_datapool_dashboard_write(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_dashboard_write(req) := {"status_code": 200, "body": {"poolId": "pool-1"}} if {
	contains(req.url, "dataset-pool")
}

mock_send_datapool_dashboard_write(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-99"}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

test_can_access_schema_granted_via_matching_dataset if {
	superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-1"}
}

test_can_access_schema_denied_wrong_dataset if {
	not superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-2"}
}

test_can_access_datasource_granted_via_tenant_cascade if {
	superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_tenant_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-anything"}
}

# An unscoped (scopeType=null) assignment is a SYSTEM role, e.g. Tenant Admin — distinct from a
# TENANT-scoped DATA role — and must NOT cascade to dataset-scoped permissions here, unlike
# permission_eval.rego's REST API scope inheritance (see has_tenant_permission's comment).
mock_send_unscoped_read(_) := {"status_code": 200, "body": mock_http.user_with_unscoped_permissions(["DATASET_PAYLOAD_READ"])}

test_can_access_datasource_denied_via_unscoped_system_role if {
	not superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_unscoped_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-anything"}
}

test_can_access_datasource_granted_via_datapool_union if {
	superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_datapool_in_pool
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-99"}
}

test_can_access_datasource_denied_different_pool if {
	not superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_datapool_other_pool
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-99"}
}

test_can_access_schema_granted_for_open_data_anonymous if {
	superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_open_dataset
		with data.config as mock_http.mock_config
		with input as {"coreDatasetId": "ds-open"}
}

test_can_access_schema_denied_for_open_draft_anonymous if {
	not superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_open_draft_dataset
		with data.config as mock_http.mock_config
		with input as {"coreDatasetId": "ds-open"}
}

test_can_access_datasource_granted_for_open_data_authenticated_without_grant if {
	superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_open_data_no_permissions
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "coreDatasetId": "ds-open"}
}

test_can_access_datasource_denied_for_closed_data_anonymous if {
	not superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_closed_dataset
		with data.config as mock_http.mock_config
		with input as {"coreDatasetId": "ds-closed"}
}

test_can_edit_core_dashboard_granted_via_matching_dataset if {
	superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_write
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6"}
}

test_can_edit_core_dashboard_denied_wrong_dataset if {
	not superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_write_wrong_dataset
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6"}
}

# Fail-secure: an unknown/never-synced dashboard (no matching Dashboard row in the platform DB,
# e.g. the resolution lookup 404s) must deny even a real, otherwise-valid grant — there's no
# dataset to check the grant against.
mock_send_dashboard_unresolvable(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_unresolvable(req) := {"status_code": 404, "body": {}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

test_can_edit_core_dashboard_denied_when_dashboard_unresolvable if {
	not superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_unresolvable
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "999"}
}

test_can_read_core_dashboard_granted_via_matching_dataset if {
	superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": true}
}

test_can_read_core_dashboard_denied_wrong_dataset if {
	not superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_read_wrong_dataset
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": true}
}

# A draft (unpublished) dashboard is visible only to a writer — see can_read_core_dashboard's comment.
# A read-only grant is not enough while the dashboard is unpublished.
test_can_read_core_dashboard_denied_for_unpublished_draft_with_read_only if {
	not superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": false}
}

# Write implies read: a user with only DATASET_DASHBOARD_UPDATE (no explicit READ grant) can still
# read — editing a dashboard already requires opening it. Unconditional on published state: a
# writer must be able to see their own draft.
test_can_read_core_dashboard_granted_via_write_permission if {
	superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_write
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": false}
}

test_can_read_core_dashboard_granted_via_tenant_cascade if {
	superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_tenant_read_dashboard_write
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": false}
}

test_can_edit_core_dashboard_granted_via_tenant_cascade if {
	superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_tenant_read_dashboard_write
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6"}
}

test_can_edit_core_dashboard_granted_via_datapool_union if {
	superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_datapool_dashboard_write
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6"}
}

test_schema_access_lists_direct_dataset_grants if {
	result := _schema_access with data.backends.superset as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
	result == {"allowed_schemas": {"ds-1"}, "is_tenant_reader": false}
}

test_schema_access_tenant_reader_via_tenant_grant if {
	result := _schema_access with data.backends.superset as _enforced_data
		with http.send as mock_send_tenant_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
	result == {"allowed_schemas": set(), "is_tenant_reader": true}
}

# DATAPOOL-scoped grant: resolved via ONE POST to the reverse (pool -> datasets) endpoint,
# disambiguated from the single dataset->pool GET by method, since both share the "dataset-pool"
# URL substring.
mock_send_datapool_schema_listing(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_schema_listing(req) := {"status_code": 200, "body": {"datasetIds": ["ds-1", "ds-2"]}} if {
	req.method == "POST"
	contains(req.url, "dataset-pool")
}

test_schema_access_includes_datapool_union if {
	result := _schema_access with data.backends.superset as _enforced_data
		with http.send as mock_send_datapool_schema_listing
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
	result == {"allowed_schemas": {"ds-1", "ds-2"}, "is_tenant_reader": false}
}

# Fail-secure: a fetch outage on the reverse lookup must not surface as an error, and must not
# grant anything beyond whatever direct grants the caller separately holds.
mock_send_datapool_schema_listing_outage(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_datapool_schema_listing_outage(req) := {"status_code": 500, "body": {}} if {
	req.method == "POST"
	contains(req.url, "dataset-pool")
}

test_schema_access_empty_when_reverse_lookup_fails if {
	result := _schema_access with data.backends.superset as _enforced_data
		with http.send as mock_send_datapool_schema_listing_outage
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
	result == {"allowed_schemas": set(), "is_tenant_reader": false}
}

# CORE owns publication. While the sync of a withdrawal is pending or failed, Superset still reports
# published=true; readers and anonymous viewers must then be denied. Editors keep access.
mock_withdrawn_in_core(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": false}} if {
	contains(req.url, "dashboard-dataset")
}

mock_withdrawn_in_core(req) := {"status_code": 200, "body": {"openDataAccess": true, "available": true}} if {
	contains(req.url, "dataset-pool")
}

mock_withdrawn_in_core(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_withdrawn_in_core_editor(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1", "released": false}} if {
	contains(req.url, "dashboard-dataset")
}

mock_withdrawn_in_core_editor(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

test_dashboard_withdrawn_in_core_is_not_public_or_readable if {
	not superset.can_view_public_dashboard with http.send as mock_withdrawn_in_core
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": true}
	not superset.can_read_core_dashboard with http.send as mock_withdrawn_in_core
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": true}
	superset.can_read_core_dashboard with http.send as mock_withdrawn_in_core_editor
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "7", "published": true}
}

# A response without released denies (fail-secure).
mock_no_core_release_state(req) := {"status_code": 200, "body": {"coreDatasetId": "ds-1"}} if {
	contains(req.url, "dashboard-dataset")
}

mock_no_core_release_state(req) := {"status_code": 200, "body": {"openDataAccess": true, "available": true}} if {
	contains(req.url, "dataset-pool")
}

test_dashboard_without_core_release_state_is_not_public if {
	not superset.can_view_public_dashboard with http.send as mock_no_core_release_state
		with data.config as mock_http.mock_config
		with input as {"externalDashboardId": "7", "published": true}
}

# =============================================================================
# SCHEMA PERMISSIONS AND GROUPS (review finding F-09)
# =============================================================================

_dataset_attributes(schema_name) := {"status_code": 200, "body": {"poolId": "pool-1", "openDataAccess": false, "available": true, "schemaName": schema_name}}

mock_send_schema_tenant_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "TENANT", "tenant-1")} if {
	contains(req.url, "user-context")
}

mock_send_schema_tenant_reader(req) := {"status_code": 200, "body": [
	{"datasetId": "ds-1", "schemaName": "baeume_1a2b3c4d"},
	{"datasetId": "ds-2", "schemaName": "verkehr_5e6f7a8b"},
	{"datasetId": "ds-3", "schemaName": "x') OR (1=1"},
]} if {
	endswith(req.url, "/schemas")
}

mock_send_schema_dataset_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_schema_dataset_reader(req) := _dataset_attributes("baeume_1a2b3c4d") if {
	endswith(req.url, "/dataset-pool/ds-1")
}

mock_send_schema_pool_reader(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_PAYLOAD_READ"], "DATAPOOL", "pool-1")} if {
	contains(req.url, "user-context")
}

mock_send_schema_pool_reader(req) := {"status_code": 200, "body": {"datasetIds": ["ds-1", "ds-2"]}} if {
	endswith(req.url, "/dataset-pool/datasets")
}

mock_send_schema_pool_reader(req) := _dataset_attributes("baeume_1a2b3c4d") if {
	endswith(req.url, "/dataset-pool/ds-1")
}

mock_send_schema_pool_reader(req) := _dataset_attributes("verkehr_5e6f7a8b") if {
	endswith(req.url, "/dataset-pool/ds-2")
}

mock_send_schema_no_permissions(req) := {"status_code": 200, "body": mock_http.user_no_permissions} if {
	contains(req.url, "user-context")
}

mock_send_schema_no_permissions(req) := mock_send_schema_tenant_reader(req) if {
	endswith(req.url, "/schemas")
}

# A tenant-wide reader gets every Dataset schema; a name outside the static-name alphabet is dropped.
test_allowed_geodata_schemas_tenant_reader_gets_all_valid_schemas if {
	superset.allowed_geodata_schemas == {"baeume_1a2b3c4d", "verkehr_5e6f7a8b"} with data.backends.superset as _enforced_data
		with http.send as mock_send_schema_tenant_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

test_allowed_geodata_schemas_dataset_reader_gets_own_schema_only if {
	superset.allowed_geodata_schemas == {"baeume_1a2b3c4d"} with data.backends.superset as _enforced_data
		with http.send as mock_send_schema_dataset_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

test_allowed_geodata_schemas_pool_reader_gets_pool_schemas if {
	superset.allowed_geodata_schemas == {"baeume_1a2b3c4d", "verkehr_5e6f7a8b"} with data.backends.superset as _enforced_data
		with http.send as mock_send_schema_pool_reader
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

test_allowed_geodata_schemas_empty_without_right if {
	superset.allowed_geodata_schemas == set() with data.backends.superset as _enforced_data
		with http.send as mock_send_schema_no_permissions
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

mock_send_groups(_) := {"status_code": 200, "body": {
	"userId": "u1",
	"externalId": "u1",
	"groups": [
		{"id": "group-1", "name": "Stadtplanung", "assignments": []},
		{"id": null, "name": "Ohne Id", "assignments": []},
		{"id": "group-3", "name": null, "assignments": []},
	],
}}

test_user_groups_returns_id_and_name_of_complete_groups if {
	superset.user_groups == {"groups": [{"id": "group-1", "name": "Stadtplanung"}]} with http.send as mock_send_groups
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

test_user_groups_undefined_for_unknown_user if {
	not superset.user_groups with http.send as mock_send_unresolvable
		with data.config as mock_http.mock_config
		with input as {"user": "u1"}
}

mock_send_unresolvable(_) := {"status_code": 404, "body": {}}

# The old key civitasDatasetId (before #2999) is not part of the contract. A Superset image or an
# authz repository that still sends it gives no access (fail closed), also with a valid grant.
test_can_access_schema_denied_for_old_key_with_grant if {
	not superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "civitasDatasetId": "ds-1"}
}

test_can_access_datasource_denied_for_old_key_with_grant if {
	not superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_dataset_read
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "civitasDatasetId": "ds-1"}
}

test_can_access_schema_denied_for_old_key_open_data_anonymous if {
	not superset.can_access_schema with data.backends.superset as _enforced_data
		with http.send as mock_send_open_dataset
		with data.config as mock_http.mock_config
		with input as {"civitasDatasetId": "ds-open"}
}

test_can_access_datasource_denied_for_old_key_open_data_authenticated if {
	not superset.can_access_datasource with data.backends.superset as _enforced_data
		with http.send as mock_send_open_data_no_permissions
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "civitasDatasetId": "ds-open"}
}

mock_send_dashboard_old_key(req) := {"status_code": 200, "body": mock_http.user_with_scoped_permissions(["DATASET_DASHBOARD_UPDATE"], "DATASET", "ds-1")} if {
	contains(req.url, "user-context")
}

mock_send_dashboard_old_key(req) := {"status_code": 200, "body": {"civitasDatasetId": "ds-1", "released": true}} if {
	req.method == "GET"
	contains(req.url, "dashboard-dataset")
}

test_core_dashboard_denied_when_repository_sends_old_key if {
	not superset.can_edit_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_old_key
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6"}
	not superset.can_read_core_dashboard with data.backends.superset as _enforced_data
		with http.send as mock_send_dashboard_old_key
		with data.config as mock_http.mock_config
		with input as {"user": "u1", "externalDashboardId": "6", "published": true}
}
