package de.civitascore.portal.service.validation;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.service.GoverningVersionLookup;
import de.civitascore.portal.service.SinkNodes;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.util.InvalidInputException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("SinkNodeReleaseValidator")
class SinkNodeReleaseValidatorTest {

  private static final String VERSION_1_0 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String VERSION_1_1 =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private SinkNodes sinkNodes;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private GoverningVersionLookup governingVersions;

  @InjectMocks private SinkNodeReleaseValidator validator;

  private final DataSet dataSet = new DataSet();
  private final List<DataSink> activeStorages = new ArrayList<>();
  private final Map<DataSink, Map<UUID, String>> tableElements = new HashMap<>();

  @BeforeEach
  void setUp() {
    dataSet.setId(UUID.randomUUID());
    available(VERSION_1_0, true);
    lenient()
        .when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
        .thenReturn(activeStorages);
  }

  private DataSink storage(DataSinkType type) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(type);
    sink.setConfigurationLogicalUrn("urn:core:platform:civitas:datasink:common:" + sink.getId());
    activeStorages.add(sink);
    return sink;
  }

  /** A table of the POSTGIS storage whose definition entry names an AVAILABLE version. */
  private DataSinkTable table(DataSink sink, String name) {
    return table(sink, name, VERSION_1_0);
  }

  private DataSinkTable table(DataSink sink, String name, String element) {
    DataSinkTable table = new DataSinkTable();
    table.setId(UUID.randomUUID());
    table.setDataSink(sink);
    table.setName(name);
    sink.getTables().add(table);
    Map<UUID, String> elements = tableElements.computeIfAbsent(sink, storage -> new HashMap<>());
    elements.put(table.getId(), element);
    lenient().when(dataSinkDefinitions.elementsById(sink)).thenReturn(elements);
    return table;
  }

  /** Gives the NGSI_LD storage the entity types, as rows and as definition entries. */
  private void entityTypes(DataSink sink, EntityTypeDefinition... types) {
    for (EntityTypeDefinition definition : types) {
      DataSinkEntityType type = new DataSinkEntityType();
      type.setId(typeId(definition.entityType()));
      type.setDataSink(sink);
      type.setEntityType(definition.entityType());
      sink.getEntityTypes().add(type);
    }
    lenient().when(dataSinkDefinitions.entityTypesOf(sink)).thenReturn(List.of(types));
  }

  /** The id of the entity type row of that name. */
  private static String typeIdText(String entityType) {
    return typeId(entityType).toString();
  }

  private static UUID typeId(String entityType) {
    return UUID.nameUUIDFromBytes(entityType.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  private Pipeline pipeline(String name, SinkNode... nodes) {
    Pipeline pipeline = new Pipeline();
    pipeline.setId(UUID.randomUUID());
    pipeline.setName(name);
    pipeline.setDataSet(dataSet);
    dataSet.getPipelines().add(pipeline);
    when(sinkNodes.of(pipeline)).thenReturn(List.of(nodes));
    return pipeline;
  }

  private static String latest(DataSink sink) {
    return sink.getConfigurationLogicalUrn() + ":latest";
  }

  private void available(String urn, boolean available) {
    lenient()
        .when(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                urn, DataStructureVersionStatus.AVAILABLE))
        .thenReturn(available);
    DataStructureVersion record = new DataStructureVersion();
    record.setDataStructureVersionStatus(
        available ? DataStructureVersionStatus.AVAILABLE : DataStructureVersionStatus.DRAFT);
    lenient()
        .when(governingVersions.governingAll(List.of(urn)))
        .thenReturn(Map.of(urn, List.of(record)));
  }

  @Test
  @DisplayName("Should pass a complete graph of every storage type")
  void passesCompleteGraph() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    DataSinkTable parking = table(postgis, "Parking");
    DataSink frost = storage(DataSinkType.FROST);
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0));
    available(VERSION_1_0, true);
    pipeline(
        "Parking",
        new SinkNode("s1", latest(postgis), parking.getId().toString(), null, null, null),
        new SinkNode("s2", latest(frost), null, "Things", null, null),
        new SinkNode("s3", latest(ngsiLd), null, null, null, typeIdText("ParkingSpot")));
    pipeline(
        "Parking 2",
        new SinkNode("s4", latest(ngsiLd), null, null, null, typeIdText("ParkingSpot")));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should reject a node that writes into no active storage")
  void rejectsNodeWithoutStorage() {
    storage(DataSinkType.FROST);
    pipeline(
        "Parking",
        new SinkNode(
            "s1",
            "urn:core:platform:civitas:datasink:common:x:latest",
            null,
            "Things",
            null,
            null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Sink node 's1' of Pipeline 'Parking'")
        .hasMessageContaining("no Data storage");
  }

  @Test
  @DisplayName("Should reject a node without sinkRef")
  void rejectsNodeWithoutSinkRef() {
    pipeline("Parking", new SinkNode("s1", null, null, null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("no Data storage");
  }

  @Test
  @DisplayName("Should reject a POSTGIS node without table")
  void rejectsPostgisNodeWithoutTable() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    pipeline("Parking", new SinkNode("s1", latest(postgis), null, null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Sink node 's1' of Pipeline 'Parking'")
        .hasMessageContaining("no table");
  }

  @Test
  @DisplayName("Should reject a POSTGIS node whose table the storage does not have")
  void rejectsPostgisNodeWithMissingTable() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    table(postgis, "roads");
    String unknown = UUID.randomUUID().toString();
    pipeline("Parking", new SinkNode("s1", latest(postgis), unknown, null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("its table '" + unknown + "' is not an active table");
  }

  @Test
  @DisplayName("Should reject a POSTGIS node whose table is scheduled for deletion")
  void rejectsPostgisNodeWithPendingTable() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    DataSinkTable table = table(postgis, "parking");
    table.setProvisioned(true);
    table.markPendingUnprovision();
    pipeline(
        "Parking", new SinkNode("s1", latest(postgis), table.getId().toString(), null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Sink node 's1' of Pipeline 'Parking'")
        .hasMessageContaining("not an active table");
  }

  @Test
  @DisplayName("Should reject a FROST node without port")
  void rejectsFrostNodeWithoutPort() {
    DataSink frost = storage(DataSinkType.FROST);
    pipeline("Parking", new SinkNode("s1", latest(frost), null, null, VERSION_1_0, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Sink node 's1' of Pipeline 'Parking'")
        .hasMessageContaining("no port");
  }

  @Test
  @DisplayName("Should reject an NGSI_LD node without entity type")
  void rejectsNgsiLdNodeWithoutEntityType() {
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0));
    available(VERSION_1_0, true);
    pipeline("Parking", new SinkNode("s1", latest(ngsiLd), null, null, VERSION_1_0, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Sink node 's1' of Pipeline 'Parking'")
        .hasMessageContaining("no entity type of the Data storage");
  }

  @Test
  @DisplayName("Should reject an NGSI_LD node whose entity type the storage does not have")
  void rejectsNgsiLdNodeWithUnknownEntityType() {
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0));
    available(VERSION_1_0, true);
    pipeline(
        "Parking", new SinkNode("s1", latest(ngsiLd), null, null, null, typeIdText("Weather")));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("no entity type of the Data storage");
  }

  @Test
  @DisplayName("Should reject an entity type whose data structure version is not AVAILABLE")
  void rejectsEntityTypeWithDraftVersion() {
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0));
    available(VERSION_1_0, false);
    pipeline(
        "Parking", new SinkNode("s1", latest(ngsiLd), null, null, null, typeIdText("ParkingSpot")));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("ParkingSpot")
        .hasMessageContaining("not AVAILABLE");
  }

  @Test
  @DisplayName("Should reject an entity type no node selects whose version is not AVAILABLE")
  void rejectsUnselectedEntityTypeWithDraftVersion() {
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(
        ngsiLd,
        new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0),
        new EntityTypeDefinition(null, "WeatherObserved", VERSION_1_1));
    available(VERSION_1_0, true);
    available(VERSION_1_1, false);
    pipeline(
        "Parking", new SinkNode("s1", latest(ngsiLd), null, null, null, typeIdText("ParkingSpot")));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("WeatherObserved")
        .hasMessageContaining("not AVAILABLE");
  }

  @Test
  @DisplayName(
      "Should reject an entity type of a storage no Pipeline writes into when not AVAILABLE")
  void rejectsEntityTypeOfUnusedStorageWithDraftVersion() {
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_0));
    available(VERSION_1_0, false);

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("ParkingSpot")
        .hasMessageContaining("not AVAILABLE");
  }

  @Test
  @DisplayName("Should reject an active table whose data structure version is not AVAILABLE")
  void rejectsTableOnUnavailableVersion() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    DataSinkTable spots = table(postgis, "spots");
    table(postgis, "zones", VERSION_1_1);
    table(postgis, "dropped", VERSION_1_1).markPendingUnprovision();
    available(VERSION_1_1, false);
    pipeline(
        "Parking", new SinkNode("s1", latest(postgis), spots.getId().toString(), null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("The table 'zones' of the Geospatial Data storage")
        .hasMessageContaining("not AVAILABLE")
        .hasMessageNotContaining("dropped")
        .hasMessageNotContaining("Pipeline 'Parking'");
  }

  @Test
  @DisplayName("Should pass a table whose version no data structure governs")
  void passesTableOfUngovernedVersion() {
    DataSink postgis = storage(DataSinkType.POSTGIS);
    DataSinkTable spots = table(postgis, "spots", VERSION_1_1);
    lenient().when(governingVersions.governingAll(List.of(VERSION_1_1))).thenReturn(Map.of());
    pipeline(
        "Parking", new SinkNode("s1", latest(postgis), spots.getId().toString(), null, null, null));

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Should name every incomplete node and every unavailable version at once")
  void namesEveryProblem() {
    DataSink frost = storage(DataSinkType.FROST);
    DataSink ngsiLd = storage(DataSinkType.NGSI_LD);
    entityTypes(ngsiLd, new EntityTypeDefinition(null, "ParkingSpot", VERSION_1_1));
    available(VERSION_1_1, false);
    pipeline("Parking", new SinkNode("s1", latest(frost), null, null, null, null));
    pipeline("Weather", new SinkNode("s2", latest(ngsiLd), null, null, null, null));

    assertThatThrownBy(() -> validator.validate(dataSet))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(
            "Sink node 's1' of Pipeline 'Parking' is not complete: it selects no port")
        .hasMessageContaining(
            "Sink node 's2' of Pipeline 'Weather' is not complete: it selects no entity type")
        .hasMessageContaining("The entity type 'ParkingSpot'");
  }

  @Test
  @DisplayName("Should pass a Dataset whose Pipelines have no sink nodes")
  void passesWithoutSinkNodes() {
    pipeline("Parking");

    assertThatCode(() -> validator.validate(dataSet)).doesNotThrowAnyException();
  }
}
