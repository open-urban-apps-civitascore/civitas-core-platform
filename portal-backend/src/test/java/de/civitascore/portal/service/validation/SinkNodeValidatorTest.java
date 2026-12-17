package de.civitascore.portal.service.validation;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DataStructureReferences;
import de.civitascore.portal.util.InvalidInputException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("SinkNodeValidator")
class SinkNodeValidatorTest {

  private static final String VERSION_1_0 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String VERSION_1_1 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataStructureReferences dataStructureReferences;

  @InjectMocks private SinkNodeValidator validator;

  private final DataSet dataSet = new DataSet();
  private final Pipeline pipeline = new Pipeline();
  private final List<DataSink> storages = new ArrayList<>();

  @BeforeEach
  void setUp() {
    dataSet.setId(UUID.randomUUID());
    pipeline.setId(UUID.randomUUID());
    pipeline.setDataSet(dataSet);
    lenient().when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(storages);
  }

  private DataSink storage(DataSinkType type) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(type);
    sink.setConfigurationLogicalUrn("urn:core:platform:civitas:datasink:common:" + sink.getId());
    storages.add(sink);
    return sink;
  }

  private static DataSinkTable table(DataSink sink, String name) {
    DataSinkTable table = new DataSinkTable();
    table.setId(UUID.randomUUID());
    table.setDataSink(sink);
    table.setName(name);
    sink.getTables().add(table);
    return table;
  }

  private static String latest(DataSink sink) {
    return sink.getConfigurationLogicalUrn() + ":latest";
  }

  private static Map<String, Object> node(String id, String sinkRef, String... selectors) {
    Map<String, Object> node = new HashMap<>();
    node.put("id", id);
    node.put("kind", "sink");
    if (sinkRef != null) {
      node.put("sinkRef", sinkRef);
    }
    for (int i = 0; i < selectors.length; i += 2) {
      node.put(selectors[i], selectors[i + 1]);
    }
    return node;
  }

  @SafeVarargs
  private static Map<String, Object> model(Map<String, Object>... nodes) {
    return Map.of("nodes", List.of(nodes));
  }

  private static Set<UUID> ids(DataSink... sinks) {
    Set<UUID> ids = new HashSet<>();
    for (DataSink sink : sinks) {
      ids.add(sink.getId());
    }
    return ids;
  }

  @Nested
  @DisplayName("Data storage reference")
  class StorageReference {

    @Test
    @DisplayName("Should pass a graph without model and without dataSinkIds")
    void passesWithoutModel() {
      assertThatCode(() -> validator.validate(pipeline, null, Set.of())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should ignore a sink node without sinkRef")
    void ignoresNodeWithoutSinkRef() {
      Map<String, Object> model = model(node("s1", null, "tableId", "unknown"));

      assertThatCode(() -> validator.validate(pipeline, model, Set.of()))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should reject a sinkRef pinned to a version")
    void rejectsPinnedSinkRef() {
      DataSink sink = storage(DataSinkType.FROST);
      Map<String, Object> model =
          model(node("s1", sink.getConfigurationLogicalUrn() + ":1.0.0", "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("s1")
          .hasMessageContaining("':latest' form");
    }

    @Test
    @DisplayName("Should reject a sinkRef with a version before ':latest'")
    void rejectsVersionBeforeLatest() {
      DataSink sink = storage(DataSinkType.FROST);
      Map<String, Object> model =
          model(node("s1", sink.getConfigurationLogicalUrn() + ":1.0.0:latest", "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("':latest' form");
    }

    @Test
    @DisplayName("Should reject a sinkRef to a storage of another dataset")
    void rejectsStorageOfOtherDataset() {
      DataSink foreign = new DataSink();
      foreign.setId(UUID.randomUUID());
      foreign.setDataSinkType(DataSinkType.FROST);
      foreign.setConfigurationLogicalUrn(
          "urn:core:platform:civitas:datasink:common:" + foreign.getId());
      Map<String, Object> model = model(node("s1", latest(foreign), "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(foreign)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active Data storage of this dataset");
    }

    @Test
    @DisplayName("Should reject a sinkRef to a storage scheduled for deletion")
    void rejectsPendingStorage() {
      DataSink sink = storage(DataSinkType.FROST);
      String logicalUrn = sink.getConfigurationLogicalUrn();
      sink.markPendingUnprovision();
      // markPendingUnprovision drops the URN; restore it so the node still matches the storage.
      sink.setConfigurationLogicalUrn(logicalUrn);
      Map<String, Object> model = model(node("s1", logicalUrn + ":latest", "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no active Data storage of this dataset");
    }
  }

  @Nested
  @DisplayName("POSTGIS")
  class Postgis {

    @Test
    @DisplayName("Should pass a node that selects an active table by its id")
    void passesActiveTable() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      DataSinkTable parking = table(sink, "parking");
      Map<String, Object> model =
          model(node("s1", latest(sink), "tableId", parking.getId().toString()));

      assertThatCode(() -> validator.validate(pipeline, model, ids(sink)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should pass a node that selects no table yet")
    void passesNodeWithoutTable() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      Map<String, Object> model = model(node("s1", latest(sink)));

      assertThatCode(() -> validator.validate(pipeline, model, ids(sink)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should reject a table that is not a table of the storage")
    void rejectsMissingTable() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      table(sink, "parking");
      String unknown = UUID.randomUUID().toString();
      Map<String, Object> model = model(node("s1", latest(sink), "tableId", unknown));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("tableId '" + unknown + "' is not a table of the Data storage");
    }

    @Test
    @DisplayName("Should reject a table scheduled for deletion")
    void rejectsPendingTable() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      DataSinkTable parking = table(sink, "parking");
      parking.markPendingUnprovision();
      Map<String, Object> model =
          model(node("s1", latest(sink), "tableId", parking.getId().toString()));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("'parking' is scheduled for deletion");
    }

    @Test
    @DisplayName("Should reject port, element and entityTypeId on a POSTGIS node")
    void rejectsForeignSelectors() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      DataSinkTable parking = table(sink, "parking");
      for (String field : List.of("port", "element", "entityTypeId")) {
        Map<String, Object> model =
            model(node("s1", latest(sink), "tableId", parking.getId().toString(), field, "Things"));

        assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
            .isInstanceOf(InvalidInputException.class)
            .hasMessageContaining(field + " does not apply");
      }
    }
  }

  @Nested
  @DisplayName("FROST")
  class Frost {

    @Test
    @DisplayName("Should pass a node with a known port and a usable element")
    void passesPortAndElement() {
      DataSink sink = storage(DataSinkType.FROST);
      Map<String, Object> model =
          model(node("s1", latest(sink), "port", "Things", "element", VERSION_1_0));

      assertThatCode(() -> validator.validate(pipeline, model, ids(sink)))
          .doesNotThrowAnyException();
      verify(dataStructureReferences).requireUsable(VERSION_1_0, "Pipeline", "model");
    }

    @Test
    @DisplayName("Should reject an unknown port and name the known ports")
    void rejectsUnknownPort() {
      DataSink sink = storage(DataSinkType.FROST);
      Map<String, Object> model = model(node("s1", latest(sink), "port", "Sensors"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Unknown port 'Sensors'")
          .hasMessageContaining("Things");
    }

    @Test
    @DisplayName("Should reject tableId and entityTypeId on a FROST node")
    void rejectsForeignSelectors() {
      DataSink sink = storage(DataSinkType.FROST);
      for (String field : List.of("tableId", "entityTypeId")) {
        Map<String, Object> model =
            model(node("s1", latest(sink), "port", "Things", field, "parking"));

        assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
            .isInstanceOf(InvalidInputException.class)
            .hasMessageContaining(field + " does not apply");
      }
    }

    @Test
    @DisplayName("Should reject an element that is not usable")
    void rejectsUnusableElement() {
      DataSink sink = storage(DataSinkType.FROST);
      doThrow(new InvalidInputException("Pipeline", "model", "not available"))
          .when(dataStructureReferences)
          .requireUsable(eq(VERSION_1_0), any(), any());
      Map<String, Object> model =
          model(node("s1", latest(sink), "port", "Things", "element", VERSION_1_0));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("not available");
    }
  }

  @Nested
  @DisplayName("NGSI_LD")
  class NgsiLd {

    /** An NGSI_LD storage with the entity type ParkingSpot. */
    private DataSinkEntityType parkingSpot(DataSink sink) {
      DataSinkEntityType type = new DataSinkEntityType();
      type.setId(UUID.randomUUID());
      type.setDataSink(sink);
      type.setEntityType("ParkingSpot");
      sink.getEntityTypes().add(type);
      return type;
    }

    @Test
    @DisplayName("Should pass a node that selects an entity type of the storage by its id")
    void passesKnownEntityType() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      DataSinkEntityType parking = parkingSpot(sink);
      Map<String, Object> model =
          model(node("s1", latest(sink), "entityTypeId", parking.getId().toString()));

      assertThatCode(() -> validator.validate(pipeline, model, ids(sink)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should reject an entity type id the storage does not have")
    void rejectsUnknownEntityType() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      parkingSpot(sink);
      String unknown = UUID.randomUUID().toString();
      Map<String, Object> model = model(node("s1", latest(sink), "entityTypeId", unknown));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining(
              "entityTypeId '" + unknown + "' is not an entity type of the Data storage");
    }

    @Test
    @DisplayName("Should pass a node that selects no entity type yet")
    void passesNodeWithoutEntityType() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      Map<String, Object> model = model(node("s1", latest(sink)));

      assertThatCode(() -> validator.validate(pipeline, model, ids(sink)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should reject tableId, port and element on an NGSI_LD node")
    void rejectsForeignSelectors() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      DataSinkEntityType parking = parkingSpot(sink);
      for (String field : List.of("tableId", "port", "element")) {
        Map<String, Object> model =
            model(
                node(
                    "s1",
                    latest(sink),
                    "entityTypeId",
                    parking.getId().toString(),
                    field,
                    "Things"));

        assertThatThrownBy(() -> validator.validate(pipeline, model, ids(sink)))
            .isInstanceOf(InvalidInputException.class)
            .hasMessageContaining(field + " does not apply");
      }
    }
  }

  @Nested
  @DisplayName("dataSinkIds")
  class DataSinkIds {

    @Test
    @DisplayName("Should reject a storage the nodes name that dataSinkIds lacks")
    void rejectsNamedStorageMissingFromIds() {
      DataSink sink = storage(DataSinkType.FROST);
      Map<String, Object> model = model(node("s1", latest(sink), "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, Set.of()))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("dataSinkIds must name exactly");
    }

    @Test
    @DisplayName("Should reject a storage in dataSinkIds that no node names")
    void rejectsIdNotNamedByNode() {
      DataSink frost = storage(DataSinkType.FROST);
      DataSink postgis = storage(DataSinkType.POSTGIS);
      Map<String, Object> model = model(node("s1", latest(frost), "port", "Things"));

      assertThatThrownBy(() -> validator.validate(pipeline, model, ids(frost, postgis)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("dataSinkIds must name exactly");
    }

    @Test
    @DisplayName("Should reject dataSinkIds for a Pipeline without model")
    void rejectsIdsWithoutModel() {
      DataSink sink = storage(DataSinkType.FROST);

      assertThatThrownBy(() -> validator.validate(pipeline, null, ids(sink)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("dataSinkIds must name exactly");
    }
  }
}
