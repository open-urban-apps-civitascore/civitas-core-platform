# CIVITAS CORE AuthZ Policy - Data Structure Lookups for Data Source Writes
#
# A data source write that names a data structure version needs read access to that version's data
# structure, unless the data source keeps the version it already has. Two facts only the AuthZ
# Repository knows:
#   1. Which version a data source is bound to now: {url}/{dataSourceId} → {"dataStructureVersionId"}
#   2. Which data structure a version belongs to:   {url}/{versionId}    → {"dataStructureId"}
#
# Both go through lib/authz_repository.rego: a failed lookup yields undefined, so every caller
# fails secure.

package civitas.authz.datastructure_fetcher

import rego.v1

import data.civitas.authz.lib.authz_repository

datasource_structure_version_url := data.config.datasource_structure_version_url if {
	data.config.datasource_structure_version_url
}

structure_version_url := data.config.structure_version_url if {
	data.config.structure_version_url
}

# bound_version(data_source_id) → the version the data source is bound to, null when it has none.
# Undefined when the data source does not exist or the lookup failed.
bound_version(data_source_id) := authz_repository.lookup(datasource_structure_version_url, data_source_id).dataStructureVersionId

# structure_of(version_id) → the data structure the version belongs to. Undefined when the version
# does not exist or the lookup failed.
structure_of(version_id) := authz_repository.lookup(structure_version_url, version_id).dataStructureId
