package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.entity.base.DataSetOwnedEntity;
import de.civitascore.portal.model.input.DataSetOwnedInputDTO;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.model.input.PipelineInputDTO;
import de.civitascore.portal.model.input.StyleInputDTO;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.util.DataSetNotEditableException;
import de.civitascore.portal.util.SagaInFlightException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.ResolvableType;
import org.springframework.core.type.filter.AssignableTypeFilter;

/**
 * Drives a real create, update and delete through each sub-entity's service and asserts the guard
 * rejects each one. The guard's own unit tests prove it decides correctly; these prove every
 * service actually calls it, which is what breaks when a hook override is added or edited without
 * one.
 *
 * <p>Entities come from the classpath and services from the context, so a sub-entity added later
 * fails {@link #everySubEntityHasAFixture()} until it is registered here — the point at which
 * whoever added it has to decide whether the guard really applies.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Sub-entity guard wiring")
class SubEntityGuardWiringIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private ApplicationContext applicationContext;
  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private DataSinkTableService dataSinkTableService;
  @Autowired private DataSinkEntityTypeService dataSinkEntityTypeService;

  private record Fixture(UUID id, DataSetOwnedInputDTO input) {}

  private final Map<Class<?>, BiFunction<PortalTestDataFactory, DataSet, Fixture>> fixtures =
      registerFixtures();

  private static Map<Class<?>, BiFunction<PortalTestDataFactory, DataSet, Fixture>>
      registerFixtures() {
    Map<Class<?>, BiFunction<PortalTestDataFactory, DataSet, Fixture>> registry =
        new LinkedHashMap<>();

    registry.put(
        Pipeline.class,
        (data, dataSet) -> {
          Pipeline pipeline = data.pipeline(dataSet);
          PipelineInputDTO input = new PipelineInputDTO();
          input.setName(pipeline.getName());
          return new Fixture(pipeline.getId(), input);
        });

    registry.put(
        DataSink.class,
        (data, dataSet) -> {
          DataSink sink = data.dataSink(dataSet);
          DataSinkInputDTO input = new DataSinkInputDTO();
          input.setDataSinkType(DataSinkType.FROST);
          return new Fixture(sink.getId(), input);
        });

    registry.put(
        Style.class,
        (data, dataSet) -> {
          Style style = data.style(dataSet);
          StyleInputDTO input = new StyleInputDTO();
          input.setName(style.getName());
          input.setSldContent("<StyledLayerDescriptor version=\"1.1.0\"/>");
          return new Fixture(style.getId(), input);
        });

    registry.put(
        Layer.class,
        (data, dataSet) -> {
          NamedApi ows = data.namedApi(dataSet, ApiStandard.OWS);
          Layer layer = data.layer(dataSet, postgisTable(data, dataSet), ows);
          LayerInputDTO input = new LayerInputDTO();
          input.setLayerName(layer.getLayerName());
          input.setTableId(layer.getTable().getId());
          return new Fixture(layer.getId(), input);
        });

    return registry;
  }

  private static DataSinkTable postgisTable(PortalTestDataFactory data, DataSet dataSet) {
    DataSink sink = data.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.POSTGIS));
    DataStructureVersion version =
        data.attachModel(
            data.dataStructureVersion(data.dataStructure()),
            data.dataStructureVersionModel("Road"));
    return data.table(sink, "roads", version.getModelUrn());
  }

  /** A table is edited through {@link DataSinkTableService}, which is no DataSetOwnedService. */
  private record TableFixture(UUID dataSinkId, UUID tableId, DataSinkTableInputDTO input) {}

  /** A rename keeps the version, so the update reaches the guard without a structure check. */
  private TableFixture tableFixture(DataSet dataSet) {
    DataSink sink =
        portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.POSTGIS));
    String element =
        portalData
            .attachModel(
                portalData.dataStructureVersion(portalData.dataStructure()),
                portalData.dataStructureVersionModel("Road"))
            .getModelUrn();
    DataSinkTable table = portalData.table(sink, "roads", element);
    DataSinkTableInputDTO input = new DataSinkTableInputDTO();
    input.setName("roads_renamed");
    input.setElement(element);
    return new TableFixture(sink.getId(), table.getId(), input);
  }

  /** A Data storage has no update; its type never changes. */
  private static final Set<Class<?>> NOT_UPDATABLE = Set.of(DataSink.class);

  static Stream<Class<?>> subEntityTypes() {
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AssignableTypeFilter(DataSetOwnedEntity.class));

    return scanner.findCandidateComponents(DataSet.class.getPackageName()).stream()
        .map(SubEntityGuardWiringIntegrationTest::loadClass)
        .sorted(Comparator.comparing(Class::getSimpleName));
  }

  /** The sub-entities whose DataSetOwnedService the parameterized sweeps drive. */
  static Stream<Class<?>> serviceSubEntityTypes() {
    return subEntityTypes().filter(type -> !OWN_SERVICE.contains(type));
  }

  /**
   * Tables and entity types are edited through their own services, which are no
   * DataSetOwnedService.
   */
  private static final Set<Class<?>> OWN_SERVICE =
      Set.of(DataSinkTable.class, DataSinkEntityType.class);

  static Stream<Class<?>> updatableSubEntityTypes() {
    return serviceSubEntityTypes().filter(type -> !NOT_UPDATABLE.contains(type));
  }

  private static Class<?> loadClass(BeanDefinition definition) {
    try {
      return Class.forName(definition.getBeanClassName());
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
  }

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  @SuppressWarnings("unchecked")
  private DataSetOwnedService<DataSetOwnedEntity, DataSetOwnedInputDTO> serviceFor(
      Class<?> entityType) {
    return (DataSetOwnedService<DataSetOwnedEntity, DataSetOwnedInputDTO>)
        Stream.of(applicationContext.getBeanNamesForType(DataSetOwnedService.class))
            .map(name -> applicationContext.getBean(name, DataSetOwnedService.class))
            .filter(service -> {
              ResolvableType resolved =
                  ResolvableType.forClass(DataSetOwnedService.class, service.getClass());
              return entityType.equals(resolved.getGeneric(0).resolve());
            })
            .findFirst()
            .orElseThrow(() ->
                new AssertionError(
                    "No DataSetOwnedService found for " + entityType.getSimpleName()));
  }

  private DataSet dataSetWith(DataSetStatus status, PendingSagaType pendingSagaType) {
    DataSet dataSet = portalData.dataSet(b -> b.dataSetStatus(DataSetStatus.DRAFT));
    dataSet.setDataSetStatus(status);
    dataSet.setPendingSagaType(pendingSagaType);
    return dataSetRepository.save(dataSet);
  }

  private Fixture fixtureFor(Class<?> entityType, DataSet dataSet) {
    return fixtures.get(entityType).apply(portalData, dataSet);
  }

  @Test
  @DisplayName("The registered fixtures are exactly the sub-entities on the classpath")
  void everySubEntityHasAFixture() {
    assertThat(subEntityTypes())
        .as(
            "An entity extending DataSetOwnedEntity is claimed to follow the dataset lifecycle. "
                + "Register a fixture so this sweep proves its service enforces that, or move the "
                + "entity off the superclass if it is editable independently of its dataset.")
        .containsExactlyInAnyOrderElementsOf(
            Stream.concat(fixtures.keySet().stream(), OWN_SERVICE.stream()).toList());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("updatableSubEntityTypes")
  @DisplayName("update() is rejected when the parent DataSet is READY")
  void updateRejectedWhenParentIsReady(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    draft.setDataSetStatus(DataSetStatus.READY);
    dataSetRepository.save(draft);

    assertThatThrownBy(
            () -> serviceFor(entityType).update(draft.getId(), fixture.id(), fixture.input()))
        .as("%s must consult the guard on update", entityType.getSimpleName())
        .isInstanceOf(DataSetNotEditableException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("updatableSubEntityTypes")
  @DisplayName("update() is rejected when the parent DataSet is AVAILABLE")
  void updateRejectedWhenParentIsAvailable(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    draft.setDataSetStatus(DataSetStatus.AVAILABLE);
    dataSetRepository.save(draft);

    assertThatThrownBy(
            () -> serviceFor(entityType).update(draft.getId(), fixture.id(), fixture.input()))
        .isInstanceOf(DataSetNotEditableException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("updatableSubEntityTypes")
  @DisplayName("update() is rejected while a saga is in flight on a DRAFT parent")
  void updateRejectedWhileSagaInFlight(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    draft.setPendingSagaType(PendingSagaType.UNRELEASE);
    dataSetRepository.save(draft);

    assertThatThrownBy(
            () -> serviceFor(entityType).update(draft.getId(), fixture.id(), fixture.input()))
        .isInstanceOf(SagaInFlightException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("serviceSubEntityTypes")
  @DisplayName("create() is rejected when the parent DataSet is READY")
  void createRejectedWhenParentIsReady(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    draft.setDataSetStatus(DataSetStatus.READY);
    dataSetRepository.save(draft);

    assertThatThrownBy(() -> serviceFor(entityType).create(draft.getId(), fixture.input()))
        .as("%s must consult the guard on create", entityType.getSimpleName())
        .isInstanceOf(DataSetNotEditableException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("serviceSubEntityTypes")
  @DisplayName("create() is rejected while a saga is in flight on a DRAFT parent")
  void createRejectedWhileSagaInFlight(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    draft.setPendingSagaType(PendingSagaType.UNRELEASE);
    dataSetRepository.save(draft);

    assertThatThrownBy(() -> serviceFor(entityType).create(draft.getId(), fixture.input()))
        .isInstanceOf(SagaInFlightException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("serviceSubEntityTypes")
  @DisplayName("delete() is rejected when the parent DataSet is READY")
  void deleteRejectedWhenParentIsReady(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    UUID id = fixture.id();
    draft.setDataSetStatus(DataSetStatus.READY);
    dataSetRepository.save(draft);

    assertThatThrownBy(() -> serviceFor(entityType).delete(draft.getId(), id))
        .as("%s must consult the guard on delete", entityType.getSimpleName())
        .isInstanceOf(DataSetNotEditableException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("serviceSubEntityTypes")
  @DisplayName("delete() is rejected while a saga is in flight on a DRAFT parent")
  void deleteRejectedWhileSagaInFlight(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);
    UUID id = fixture.id();
    draft.setPendingSagaType(PendingSagaType.UNRELEASE);
    dataSetRepository.save(draft);

    assertThatThrownBy(() -> serviceFor(entityType).delete(draft.getId(), id))
        .isInstanceOf(SagaInFlightException.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("updatableSubEntityTypes")
  @DisplayName("update() is accepted on a DRAFT parent with no saga in flight")
  void updateAcceptedOnDraftParent(Class<?> entityType) {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    Fixture fixture = fixtureFor(entityType, draft);

    assertThatCode(
            () -> serviceFor(entityType).update(draft.getId(), fixture.id(), fixture.input()))
        .as("The guard must not reject a DRAFT parent")
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Table create, update and delete are rejected when the parent DataSet is READY")
  void tableChangesRejectedWhenParentIsReady() {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    TableFixture fixture = tableFixture(draft);
    draft.setDataSetStatus(DataSetStatus.READY);
    dataSetRepository.save(draft);

    assertTableChangesRejected(draft, fixture, DataSetNotEditableException.class);
  }

  @Test
  @DisplayName("Table create, update and delete are rejected while a saga is in flight")
  void tableChangesRejectedWhileSagaInFlight() {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    TableFixture fixture = tableFixture(draft);
    draft.setPendingSagaType(PendingSagaType.UNRELEASE);
    dataSetRepository.save(draft);

    assertTableChangesRejected(draft, fixture, SagaInFlightException.class);
  }

  @Test
  @DisplayName("Table update is accepted on a DRAFT parent with no saga in flight")
  void tableUpdateAcceptedOnDraftParent() {
    DataSet draft = dataSetWith(DataSetStatus.DRAFT, null);
    TableFixture fixture = tableFixture(draft);

    assertThatCode(() ->
            dataSinkTableService.update(
                draft.getId(), fixture.dataSinkId(), fixture.tableId(), fixture.input()))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("Entity type create is rejected when the parent DataSet is READY or a saga runs")
  void entityTypeCreateRejectedUnlessEditable() {
    DataSet ready = dataSetWith(DataSetStatus.READY, null);
    DataSet inFlight = dataSetWith(DataSetStatus.DRAFT, PendingSagaType.UNRELEASE);

    assertThatThrownBy(() -> createEntityType(ready))
        .isInstanceOf(DataSetNotEditableException.class);
    assertThatThrownBy(() -> createEntityType(inFlight)).isInstanceOf(SagaInFlightException.class);
  }

  private void createEntityType(DataSet dataSet) {
    DataSink sink =
        portalData.attachSinkConfiguration(
            portalData.dataSink(dataSet, null, s -> s.setDataSinkType(DataSinkType.NGSI_LD)),
            Map.of());
    DataSinkEntityTypeInputDTO input = new DataSinkEntityTypeInputDTO();
    input.setEntityType("WeatherObserved");
    input.setElement(
        "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0");
    dataSinkEntityTypeService.create(dataSet.getId(), sink.getId(), input);
  }

  private void assertTableChangesRejected(
      DataSet dataSet, TableFixture fixture, Class<? extends Throwable> expected) {
    DataSinkTableInputDTO newTable = new DataSinkTableInputDTO();
    newTable.setName("bridges");
    newTable.setElement(fixture.input().getElement());

    assertThatThrownBy(
            () -> dataSinkTableService.create(dataSet.getId(), fixture.dataSinkId(), newTable))
        .isInstanceOf(expected);
    assertThatThrownBy(() ->
            dataSinkTableService.update(
                dataSet.getId(), fixture.dataSinkId(), fixture.tableId(), fixture.input()))
        .isInstanceOf(expected);
    assertThatThrownBy(() ->
            dataSinkTableService.delete(dataSet.getId(), fixture.dataSinkId(), fixture.tableId()))
        .isInstanceOf(expected);
  }
}
