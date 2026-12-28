# CIVITAS CORE AuthZ Policy - Rules on Request Facts
#
# Some permissions depend on an object the request body names, for example the data pool a
# dataset moves to. An endpoint opts in per method in its backend data file:
#
#   "/v1/datasets": {"POST": "DATASET_CREATE", "_facts_rules": {"POST": "dataset_create"}}
#
# A rule is an ADDITIONAL condition: permission_eval.has_permission requires the route's own
# permission AND `satisfied`. A rule can therefore only narrow a decision, never widen it. The
# backend executes only the values these rules saw (RequestFactsVerifier).
#
# Rules here may call permission_eval.user_has_permission, never permission_eval.has_permission:
# that rule depends on `satisfied`, so the call would be recursive.
#
# Fail-secure: an unknown rule name or a failed AuthZ Repository lookup leaves the rule undefined,
# and so does a missing or non-ok facts header for a rule that reads facts, so `satisfied` stays
# false.
#
# To add a case: see "To add a case" in authz/rego/README.md.

package civitas.authz.facts_rules

import rego.v1

import data.civitas.authz.dataset_pool_fetcher
import data.civitas.authz.datastructure_fetcher
import data.civitas.authz.permission_eval
import data.civitas.authz.request_facts
import data.civitas.authz.resource_mapping

# Rule name of the matched endpoint for this method; undefined when the endpoint has none.
rule_name := permission_eval.endpoint_config._facts_rules[resource_mapping.request_method]

default satisfied := false

satisfied if not rule_name

satisfied if {
	rule_name == "dataset_create"
	dataset_create
}

satisfied if {
	rule_name == "dataset_move"
	dataset_move
}

satisfied if {
	rule_name == "datasource_write"
	datasource_datapools
	datasource_structure
	datasource_api_call_structures
}

satisfied if {
	rule_name == "datastructure_create_from_version"
	datastructure_create_from_version
}

satisfied if {
	rule_name == "use_case_install"
	use_case_install
}

# =============================================================================
# DATASET IN A DATA POOL
# =============================================================================
# Moving a dataset follows "delete here, create there": the caller needs DATASET_CREATE where the
# dataset ends up. No pool means the tenant, so leaving every pool needs DATASET_CREATE
# tenant-wide.

# POST /v1/datasets: create in the body's pool, or without a pool (null or absent).
dataset_create if {
	request_facts.ok
	may_create_in(request_facts.value_or_null("/datapoolId"))
}

# POST /v1/datasets/{id}/move with {"datapoolId": B|null}. Rights on the old pool are checked on
# the stored pool.
dataset_move if {
	request_facts.has("/datapoolId")
	stored := dataset_pool_fetcher.attributes(resource_mapping.resource_id)
	may_release_if_available(stored.status)
	may_leave(stored.poolId)
	may_create_in(request_facts.value("/datapoolId"))
}

# An AVAILABLE dataset is published: changing who may access it needs DATASET_RELEASE as well,
# like any other change to a released dataset (released/meta). Undefined status denies.
may_release_if_available(status) if {
	is_string(status)
	status != "AVAILABLE"
}

may_release_if_available("AVAILABLE") if {
	permission_eval.user_has_permission("DATASET_RELEASE")
}

may_leave(pool_id) if pool_id == null

may_leave(pool_id) if {
	request_facts.is_uuid(pool_id)
	holds_on_pool("DATAPOOL_UPDATE", pool_id)
}

may_create_in(pool_id) if {
	pool_id == null
	permission_eval.holds_tenant_wide("DATASET_CREATE")
}

may_create_in(pool_id) if {
	request_facts.is_uuid(pool_id)
	holds_on_pool("DATASET_CREATE", pool_id)
}

# =============================================================================
# DATA SOURCE DATAPOOL SCOPE
# =============================================================================
# Data source writes use the rule datasource_write: this condition AND the data structure version
# condition below.
#
# A data source with a SPECIFIC Datapool Scope names the pools allowed to use it. The caller must
# be able to read every pool named. An absent or null list adds no condition; the backend then
# keeps the stored pools unchanged.

datasource_datapools if {
	request_facts.ok
	request_facts.value_or_null("/datapoolScope/datapoolIds") == null
}

datasource_datapools if {
	pool_ids := request_facts.value("/datapoolScope/datapoolIds")
	is_array(pool_ids)
	every pool_id in pool_ids {
		request_facts.is_uuid(pool_id)
		holds_on_pool("DATAPOOL_READ", pool_id)
	}
}

# =============================================================================
# DATA SOURCE DATA STRUCTURE VERSION
# =============================================================================
# A data source bound to a data structure version exposes that structure, so binding one needs
# DATASTRUCTURE_READ on its data structure. Keeping the version the data source already has needs
# no check: a form that re-sends every field must not fail for a caller who may edit the data source
# but not read its structure. An absent or null version binds nothing new.

datasource_structure if {
	request_facts.ok
	request_facts.value_or_null("/dataStructureVersionId") == null
}

datasource_structure if {
	version := request_facts.value("/dataStructureVersionId")
	request_facts.is_uuid(version)
	resource_mapping.is_resource_endpoint
	datastructure_fetcher.bound_version(resource_mapping.resource_id) == lower(version)
}

datasource_structure if {
	version := request_facts.value("/dataStructureVersionId")
	request_facts.is_uuid(version)
	holds_on_structure("DATASTRUCTURE_READ", datastructure_fetcher.structure_of(lower(version)))
}

# =============================================================================
# DATA SOURCE API CALL DATA STRUCTURES
# =============================================================================
# Each API call of an HTTP data source may name a data structure version of its own. Every version
# the body names needs DATASTRUCTURE_READ on its data structure, also an unchanged one: the stored
# API calls live in Model Forge, which OPA does not read. Absent API calls add no condition; the
# backend then keeps the stored ones.

api_call_versions := "/connector/apiCalls/*/dataStructureVersionId"

datasource_api_call_structures if {
	request_facts.ok
	not request_facts.has(api_call_versions)
}

datasource_api_call_structures if {
	versions := request_facts.value(api_call_versions)
	is_array(versions)
	every version in versions {
		request_facts.is_uuid(version)
		holds_on_structure("DATASTRUCTURE_READ", datastructure_fetcher.structure_of(lower(version)))
	}
}

# =============================================================================
# DATA STRUCTURE FROM A VERSION
# =============================================================================
# POST /v1/datastructures/{id}/versions/{id}/duplicate-as-datastructure reads the source, which the
# route's DATASTRUCTURE_READ on {id} covers, and creates a data structure. On this resource route a
# DATASTRUCTURE_CREATE scoped to the source would count, so the rule requires it tenant-wide, as
# POST /v1/datastructures does. The rule reads no fact.

datastructure_create_from_version if permission_eval.holds_tenant_wide("DATASTRUCTURE_CREATE")

# =============================================================================
# USE CASE INSTALL
# =============================================================================
# POST /v1/use-cases installs a package into the body's pool. The install creates the Datasets of
# the package in that pool, as POST /v1/datasets does, and Data sources whose Datapool Scope names
# only that pool, as POST /v1/datasources does. So the caller needs DATASET_CREATE and
# DATAPOOL_READ on the pool. A use case has no scope, so the route permissions need a tenant-wide
# grant, and DATASET_CREATE always holds on the pool today: DATAPOOL_READ is the condition that
# counts. The backend refuses Data sources and Datasets without a pool, so a null or absent pool
# adds no condition.
#
# The gateway copies each allow-listed field of the body, also a field that this endpoint does not
# have. The backend trusts the ids in the facts, so an id that this rule did not check must not
# pass: the rule denies a request whose facts name more than the pool.
#
# The Data sources read the data structure versions that the install creates in the same request.
# OPA cannot see these ids. The backend vouches for them and for the pool that this rule checked
# (UseCaseService, RequestFactsVerifier.withVouchedIds).

use_case_install if {
	names_only_the_pool
	request_facts.value_or_null("/datapoolId") == null
}

use_case_install if {
	names_only_the_pool
	pool_id := request_facts.value("/datapoolId")
	request_facts.is_uuid(pool_id)
	holds_on_pool("DATASET_CREATE", pool_id)
	holds_on_pool("DATAPOOL_READ", pool_id)
}

names_only_the_pool if {
	request_facts.ok
	object.keys(request_facts.facts) - {"/datapoolId"} == set()
}

# =============================================================================
# HELPERS
# =============================================================================

holds_on_pool(perm, _) if permission_eval.holds_tenant_wide(perm)

holds_on_structure(perm, _) if permission_eval.holds_tenant_wide(perm)

holds_on_structure(perm, structure_id) if {
	permission_eval.scoped_has_permission(perm, "DATASTRUCTURE", structure_id)
}

# Assignments carry lower-case ids; the backend parses ids case-insensitively.
holds_on_pool(perm, pool_id) if permission_eval.datapool_has_permission(perm, lower(pool_id))
