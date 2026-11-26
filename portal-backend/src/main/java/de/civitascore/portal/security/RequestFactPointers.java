package de.civitascore.portal.security;

import java.util.List;

/**
 * The body fields OPA decides on, as JSON pointers. The gateway plugin copies exactly these into
 * {@link RequestFactsVerifier#HEADER_NAME}; the rules on them are in
 * authz/rego/policy/facts_rules.rego.
 */
public interface RequestFactPointers {

  /** Target data pool of a dataset create or move. */
  String DATAPOOL_ID = "/datapoolId";

  /** Data pools a data source with a SPECIFIC Datapool Scope may be used in. */
  String DATAPOOL_SCOPE_IDS = "/datapoolScope/datapoolIds";

  /** Data structure version a data source is bound to. */
  String DATA_STRUCTURE_VERSION_ID = "/dataStructureVersionId";

  /** Data structure versions of the API calls of an HTTP data source; "*" walks the list. */
  String API_CALL_DATA_STRUCTURE_VERSION_IDS = "/connector/apiCalls/*/dataStructureVersionId";

  /** Every pointer, in the order of the gateway plugin's field list. */
  List<String> ALL =
      List.of(
          DATAPOOL_ID,
          DATAPOOL_SCOPE_IDS,
          DATA_STRUCTURE_VERSION_ID,
          API_CALL_DATA_STRUCTURE_VERSION_IDS);
}
