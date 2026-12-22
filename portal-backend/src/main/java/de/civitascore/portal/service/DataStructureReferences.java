package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.util.InvalidInputException;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Checks a reference from a table or an entity type of a Data storage to a Data structure version:
 * a CORE URN pinned to a SemVer version, the form the deployment accepts ({@link CoreUrn}), that
 * resolves to an existing model the caller may read.
 */
@Component
@RequiredArgsConstructor
public class DataStructureReferences {

  private final ModelRegistryGateway modelRegistryGateway;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final ScopeAccessAuthorizer scopeAccessAuthorizer;

  /**
   * @param resource the resource type the error names
   * @param field the field the error names
   * @throws InvalidInputException if the reference is malformed, unknown or not readable
   */
  public void requireUsable(Object elementRaw, String resource, String field) {
    if (!(elementRaw instanceof String urn) || !CoreUrn.isValid(urn)) {
      throw new InvalidInputException(
          resource, field, "element must be a CORE URN pinned to a version");
    }
    if (modelRegistryGateway.fetchModel(urn).isEmpty()) {
      throw notAvailable(resource, field);
    }
    authorize(urn, resource, field);
  }

  /**
   * The URN's UUID is the id of the owning portal DataStructure, which is DATASTRUCTURE-scoped and
   * so not covered by the DATASET-typed route header. An unknown and an unauthorized structure fail
   * alike, otherwise the difference is an existence oracle over structure URNs; the real denial is
   * logged by {@link ScopeAccessAuthorizer} for audit.
   */
  private void authorize(String elementUrn, String resource, String field) {
    UUID dataStructureId =
        modelRegistryGateway
            .modelIdOf(elementUrn)
            .filter(dataStructureVersionRepository::existsByDataStructure_Id)
            .orElseThrow(() -> notAvailable(resource, field));
    try {
      scopeAccessAuthorizer.authorizeReferences(ScopeType.DATASTRUCTURE, Set.of(dataStructureId));
    } catch (AccessDeniedException e) {
      throw notAvailable(resource, field);
    }
  }

  private static InvalidInputException notAvailable(String resource, String field) {
    return new InvalidInputException(resource, field, "Referenced DataStructure is not available");
  }
}
