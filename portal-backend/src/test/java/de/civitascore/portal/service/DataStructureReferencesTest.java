package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.util.InvalidInputException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("DataStructureReferences")
class DataStructureReferencesTest {

  private static final UUID STRUCTURE_ID = UUID.fromString("5cf6e9e7-fa0d-877a-bda7-df0cc339e439");
  private static final String ELEMENT_URN =
      "urn:core:platform:civitas:element:common:" + STRUCTURE_ID + ":1.0.0";
  private static final String RESOURCE = "DataSinkTable";
  private static final String FIELD = "element";

  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private ScopeAccessAuthorizer scopeAccessAuthorizer;

  @InjectMocks private DataStructureReferences references;

  @BeforeEach
  void usableReference() {
    when(modelRegistryGateway.fetchModel(ELEMENT_URN))
        .thenReturn(Optional.of(mock(ModelRegistryGateway.RegistryDocument.class)));
    when(modelRegistryGateway.modelIdOf(ELEMENT_URN)).thenReturn(Optional.of(STRUCTURE_ID));
    when(dataStructureVersionRepository.existsByDataStructure_Id(STRUCTURE_ID)).thenReturn(true);
  }

  @Test
  @DisplayName("Accepts a pinned reference and authorizes the structure whose id it carries")
  void authorizesTheStructureTheReferenceNames() {
    references.requireUsable(ELEMENT_URN, RESOURCE, FIELD);

    verify(scopeAccessAuthorizer)
        .authorizeReferences(ScopeType.DATASTRUCTURE, Set.of(STRUCTURE_ID));
  }

  @Test
  @DisplayName("Rejects a reference that is not pinned to a version before any lookup")
  void rejectsAnUnpinnedReference() {
    String latest = "urn:core:platform:civitas:element:common:" + STRUCTURE_ID + ":latest";

    assertThatThrownBy(() -> references.requireUsable(latest, RESOURCE, FIELD))
        .isInstanceOf(InvalidInputException.class)
        .hasMessage("element must be a CORE URN pinned to a version");
    assertThatThrownBy(() -> references.requireUsable(42, RESOURCE, FIELD))
        .isInstanceOf(InvalidInputException.class);
    verifyNoInteractions(modelRegistryGateway, scopeAccessAuthorizer);
  }

  @Test
  @DisplayName("An unauthorized, an unknown and a missing structure fail identically")
  void unauthorizedUnknownAndMissingAreIndistinguishable() {
    InvalidInputException unauthorized =
        failureWhen(() ->
            doThrow(new AccessDeniedException("denied"))
                .when(scopeAccessAuthorizer)
                .authorizeReferences(eq(ScopeType.DATASTRUCTURE), any()));
    InvalidInputException unknown =
        failureWhen(() ->
            when(dataStructureVersionRepository.existsByDataStructure_Id(STRUCTURE_ID))
                .thenReturn(false));
    InvalidInputException missing =
        failureWhen(
            () -> when(modelRegistryGateway.fetchModel(ELEMENT_URN)).thenReturn(Optional.empty()));

    for (InvalidInputException other : new InvalidInputException[] {unknown, missing}) {
      assertThat(other.getMessage()).isEqualTo(unauthorized.getMessage());
      assertThat(other.getResourceType()).isEqualTo(unauthorized.getResourceType());
      assertThat(other.getResourceId()).isEqualTo(unauthorized.getResourceId());
      assertThat(other.getResourceInfo()).isEqualTo(unauthorized.getResourceInfo());
    }
    assertThat(unauthorized.getMessage())
        .isEqualTo("Referenced DataStructure is not available")
        .doesNotContain(ELEMENT_URN);
  }

  @Test
  @DisplayName("Rejects a reference whose model names no structure")
  void rejectsAReferenceWithoutStructure() {
    when(modelRegistryGateway.modelIdOf(ELEMENT_URN)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> references.requireUsable(ELEMENT_URN, RESOURCE, FIELD))
        .isInstanceOf(InvalidInputException.class)
        .hasMessage("Referenced DataStructure is not available");
    verifyNoInteractions(scopeAccessAuthorizer);
  }

  private InvalidInputException failureWhen(Runnable stub) {
    usableReference();
    stub.run();
    return assertThrows(
        InvalidInputException.class, () -> references.requireUsable(ELEMENT_URN, RESOURCE, FIELD));
  }
}
