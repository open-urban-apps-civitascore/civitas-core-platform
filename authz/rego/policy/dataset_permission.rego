# CIVITAS CORE AuthZ - Dataset permissions of a user context
#
# The DATA permission checks that the Trino and Superset policies share. Each caller resolves its
# own user context (Trino and Superset send the Keycloak sub, not an X-Userinfo header) and passes
# it in.
#
# TENANT-scoped assignments cascade to every dataset. These rules deliberately exclude
# scopeType == null (a SYSTEM role assignment, e.g. Tenant Admin), unlike permission_eval.rego's
# REST API scope inheritance, where an unscoped SYSTEM role is meant to cascade to every resource.
# A SYSTEM role can never hold a DATA permission (RoleService rejects it), so this permission set
# would never contain one anyway; but not filtering scopeType here would leave open a silent
# tenant-wide leak the moment that invariant is violated (e.g. by RoleInitializer's seed path,
# which bypasses that check).
package civitas.authz.dataset_permission

import rego.v1

import data.civitas.authz.dataset_pool_fetcher

# The ids of the scopes of this type in which the user holds the permission.
scope_ids(user_context, permission, scope_type) := {a.scopeId |
	some group in user_context.groups
	some a in group.assignments
	permission in a.permissions
	a.scopeType == scope_type
}

has_tenant_permission(user_context, permission) if {
	some group in user_context.groups
	some a in group.assignments
	permission in a.permissions
	a.scopeType == "TENANT"
}

has_permission(user_context, permission, _) if {
	has_tenant_permission(user_context, permission)
}

has_permission(user_context, permission, dataset_id) if {
	dataset_id
	dataset_id in scope_ids(user_context, permission, "DATASET")
}

# A DATAPOOL grant covers every dataset in that pool.
has_permission(user_context, permission, dataset_id) if {
	dataset_id
	pool_ids := scope_ids(user_context, permission, "DATAPOOL")
	count(pool_ids) > 0
	dataset_pool_fetcher.pool_of(dataset_id) in pool_ids
}

# The same check on the attributes of a dataset that the caller already resolved (for example by
# its schema), without a second lookup of its data pool.
has_permission_on(user_context, permission, _) if {
	has_tenant_permission(user_context, permission)
}

has_permission_on(user_context, permission, attributes) if {
	attributes.datasetId in scope_ids(user_context, permission, "DATASET")
}

has_permission_on(user_context, permission, attributes) if {
	attributes.poolId != null
	attributes.poolId in scope_ids(user_context, permission, "DATAPOOL")
}
