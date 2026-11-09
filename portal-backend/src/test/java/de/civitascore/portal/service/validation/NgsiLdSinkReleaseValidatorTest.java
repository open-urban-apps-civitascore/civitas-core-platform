package de.civitascore.portal.service.validation;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("NgsiLdSinkReleaseValidator")
class NgsiLdSinkReleaseValidatorTest {

  private static final String VERSION_1_0 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String VERSION_1_1 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private ModelRegistryGateway modelRegistryGateway;

  @InjectMocks private NgsiLdSinkReleaseValidator validator;

  private final Map<String, Map<String, Object>> storedDocuments = new HashMap<>();
  private final DataSet dataSet = new DataSet();

  @BeforeEach
  void stubRegistry() {
    dataSet.setId(UUID.randomUUID());
    lenient()
        .when(modelRegistryGateway.fetchPayload(any()))
        .thenAnswer(
            inv ->
                Optional.ofNullable(storedDocuments.get(inv.<String>getArgument(0)))
                    .map(doc -> new ModelRegistryGateway.RegistryDocument(doc, null)));
  }

  private DataSink sink(DataSinkType type, String entityType, String element) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(type);
    String urn = "urn:core:platform:civitas:datasink:common:" + sink.getId() + ":1.0.0";
    sink.setConfigurationUrn(urn);
    Map<String, Object> document = new HashMap<>();
    document.put("entityType", entityType);
    if (element != null) {
      document.put("element", element);
    }
    storedDocuments.put(urn, document);
    return sink;
  }

  private void available(String urn, boolean available) {
    lenient()
        .when(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                urn, DataStructureVersionStatus.AVAILABLE))
        .thenReturn(available);
  }

  @Test
  @DisplayName("Should pass an NGSI_LD sink pinned to an AVAILABLE data structure version (R-8)")
  void passesSinkPinnedToAvailableVersion() {
    available(VERSION_1_0, true);
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(List.of(sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0)));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should reject an NGSI_LD sink pinned to a DRAFT data structure version (R-8)")
  void rejectsSinkPinnedToDraftVersion() {
    available(VERSION_1_0, false);
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(List.of(sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0)));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("ParkingSpot")
        .hasMessageContaining("not AVAILABLE");
  }

  @Test
  @DisplayName("Should reject an NGSI_LD sink without a stored configuration")
  void rejectsSinkWithoutConfiguration() {
    DataSink sink = sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0);
    sink.setConfigurationUrn(null);
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(List.of(sink));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("no data structure version");
  }

  @Test
  @DisplayName("Should not check a removed NGSI_LD sink that waits for the release")
  void ignoresSinkPendingUnprovision() {
    available(VERSION_1_0, true);
    DataSink active = sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0);
    DataSink pending = sink(DataSinkType.NGSI_LD, "WeatherObserved", VERSION_1_0);
    pending.setProvisioned(true);
    pending.markPendingUnprovision(null);
    lenient()
        .when(dataSinkRepository.findByDataSetId(dataSet.getId()))
        .thenReturn(List.of(active, pending));
    lenient()
        .when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(List.of(active));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should not check the pin of a POSTGIS or FROST sink")
  void ignoresOtherSinkTypes() {
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(List.of(sink(DataSinkType.POSTGIS, null, VERSION_1_0)));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should pass two NGSI_LD sinks of one entity type with the same version (D5)")
  void passesTwoSinksOfOneTypeWithSameVersion() {
    available(VERSION_1_0, true);
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(
            List.of(
                sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0),
                sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0)));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should reject two NGSI_LD sinks of one entity type with other versions (D6)")
  void rejectsTwoSinksOfOneTypeWithOtherVersions() {
    available(VERSION_1_0, true);
    available(VERSION_1_1, true);
    when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(
            List.of(
                sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_0),
                sink(DataSinkType.NGSI_LD, "ParkingSpot", VERSION_1_1)));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(UniqueConstraintViolationException.class)
        .hasMessageContaining("ParkingSpot")
        .hasMessageContaining("same data structure version");
  }
}
