package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.LayerMapper;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.StyleRepository;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LayerServiceTest {

  @Mock private LayerRepository layerRepository;
  @Mock private LayerMapper layerMapper;
  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataSinkTableRepository dataSinkTableRepository;
  @Mock private StyleRepository styleRepository;

  @Mock private DataSetMutationGuard dataSetMutationGuard;

  @InjectMocks private LayerService layerService;

  private final NamedApi owsApi =
      NamedApi.builder().name("Maps").slug("maps").standard(ApiStandard.OWS).build();

  /** A dataset with an OWS API, which every Layer needs. */
  private DataSet dataSet(UUID id) {
    DataSet ds = new DataSet();
    ds.setId(id);
    ds.setName("ds-" + id);
    ds.getNamedApis().add(owsApi);
    return ds;
  }

  /** An active table of an active POSTGIS storage of the dataset. */
  private DataSinkTable table(UUID id, DataSet ds) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(ds);
    sink.setDataSinkType(DataSinkType.POSTGIS);
    DataSinkTable table = new DataSinkTable();
    table.setId(id);
    table.setDataSet(ds);
    table.setDataSink(sink);
    table.setName("roads");
    sink.getTables().add(table);
    return table;
  }

  private LayerInputDTO baseInput(UUID dataSetId, UUID tableId) {
    LayerInputDTO input = new LayerInputDTO();
    input.setDataSetId(dataSetId);
    input.setTableId(tableId);
    input.setLayerName("test-layer");
    return input;
  }

  @Nested
  @DisplayName("postConvertToEntity()")
  class PostConvertToEntity {

    @Test
    @DisplayName("Should resolve dataset and table from input IDs")
    void shouldResolveDatasetAndTable() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      LayerInputDTO input = baseInput(dataSetId, tableId);
      Layer entity = new Layer();
      entity.setLayerName("test-layer");

      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(layerRepository.findByDataSetIdAndLayerName(dataSetId, "test-layer"))
          .thenReturn(Optional.empty());
      when(layerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      Layer result = layerService.create(input);

      assertThat(result.getDataSet()).isSameAs(ds);
      assertThat(result.getTable()).isSameAs(table);
      assertThat(result.getNamedApi()).isSameAs(owsApi);
    }

    @Test
    @DisplayName("Should reject a Layer in a dataset without an OWS API")
    void shouldRejectLayerWithoutOwsApi() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);
      ds.setNamedApis(
          List.of(NamedApi.builder().name("s").slug("s").standard(ApiStandard.STA).build()));
      DataSinkTable table = table(tableId, ds);
      when(layerMapper.toEntity(any())).thenReturn(new Layer());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("no named API that publishes Layers");
    }

    @Test
    @DisplayName("Should reject a table scheduled for deletion")
    void shouldRejectPendingTable() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);
      DataSinkTable table = table(tableId, ds);
      table.markPendingUnprovision();
      when(layerMapper.toEntity(any())).thenReturn(new Layer());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("scheduled for deletion");
    }

    @Test
    @DisplayName("Should reject an active table of a storage scheduled for deletion")
    void shouldRejectTableOfPendingStorage() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);
      DataSinkTable table = table(tableId, ds);
      // A pending storage marks its tables too; detach it so only the storage state is tested.
      DataSink pendingStorage = new DataSink();
      pendingStorage.setDataSet(ds);
      pendingStorage.markPendingUnprovision();
      table.setDataSink(pendingStorage);
      when(layerMapper.toEntity(any())).thenReturn(new Layer());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("scheduled for deletion");
    }

    @Test
    @DisplayName("Should throw ResourceNotFoundException when dataset not found")
    void shouldThrowWhenDatasetNotFound() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Should throw ResourceNotFoundException when the table is not found")
    void shouldThrowWhenTableNotFound() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName(
        "Should throw ResourceNotFoundException when the table belongs to a different dataset")
    void shouldThrowWhenTableFromWrongDataset() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSet otherDataSet = dataSet(UUID.randomUUID());
      DataSinkTable table = table(tableId, otherDataSet);

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName(
        "Should not find a table of a different dataset that is scheduled for deletion, without"
            + " naming it")
    void shouldNotFindPendingTableFromWrongDataset() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);
      DataSinkTable table = table(tableId, dataSet(UUID.randomUUID()));
      table.setName("foreign_table");
      table.markPendingUnprovision();
      when(layerMapper.toEntity(any())).thenReturn(new Layer());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));

      assertThatThrownBy(() -> layerService.create(baseInput(dataSetId, tableId)))
          .isInstanceOf(ResourceNotFoundException.class)
          .hasMessageNotContaining("foreign_table");
    }

    @Test
    @DisplayName(
        "Should throw ResourceNotFoundException when a referenced alternative Style is not found")
    void shouldThrowWhenAlternativeStyleNotFound() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      UUID knownStyleId = UUID.randomUUID();
      UUID unknownStyleId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      Style knownStyle = new Style();
      knownStyle.setId(knownStyleId);

      LayerInputDTO input = baseInput(dataSetId, tableId);
      input.setAlternativeStyleIds(List.of(knownStyleId, unknownStyleId));

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(styleRepository.findAllById(List.of(knownStyleId, unknownStyleId)))
          .thenReturn(List.of(knownStyle));

      assertThatThrownBy(() -> layerService.create(input))
          .isInstanceOf(ResourceNotFoundException.class);
    }
  }

  @Nested
  @DisplayName("preSave() — uniqueness")
  class PreSave {

    @Test
    @DisplayName(
        "Should throw UniqueConstraintViolationException when layerName already exists in dataset")
    void shouldThrowOnDuplicateLayerName() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      LayerInputDTO input = baseInput(dataSetId, tableId);
      Layer entity = new Layer();
      entity.setDataSet(ds);
      entity.setTable(table);
      entity.setLayerName("test-layer");

      Layer existing = new Layer();
      existing.setId(UUID.randomUUID());

      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(layerRepository.findByDataSetIdAndLayerName(dataSetId, "test-layer"))
          .thenReturn(Optional.of(existing));

      assertThatThrownBy(() -> layerService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class);
    }

    @Test
    @DisplayName("Should throw when a Layer of another table of the dataset uses the layerName")
    void shouldThrowOnDuplicateLayerNameAcrossTables() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      DataSinkTable siblingTable = table(UUID.randomUUID(), ds);

      Layer onSiblingTable = new Layer();
      onSiblingTable.setId(UUID.randomUUID());
      onSiblingTable.setDataSet(ds);
      onSiblingTable.setTable(siblingTable);
      onSiblingTable.setLayerName("test-layer");

      LayerInputDTO input = baseInput(dataSetId, tableId);
      Layer entity = new Layer();
      entity.setDataSet(ds);
      entity.setTable(table);
      entity.setLayerName("test-layer");

      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(layerRepository.findByDataSetIdAndLayerName(dataSetId, "test-layer"))
          .thenReturn(Optional.of(onSiblingTable));

      assertThatThrownBy(() -> layerService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class);
    }

    @Test
    @DisplayName("Should not throw when updating a Layer with its own existing layerName")
    void shouldAllowUpdateWithSameLayerName() {
      UUID layerId = UUID.randomUUID();
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      Layer existingLayer = new Layer();
      existingLayer.setId(layerId);
      existingLayer.setDataSet(ds);
      existingLayer.setTable(table);
      existingLayer.setLayerName("test-layer");

      LayerInputDTO input = baseInput(dataSetId, tableId);

      when(layerRepository.findById(layerId)).thenReturn(Optional.of(existingLayer));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(layerRepository.findByDataSetIdAndLayerName(dataSetId, "test-layer"))
          .thenReturn(Optional.of(existingLayer));
      when(layerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThatCode(() -> layerService.update(layerId, input)).doesNotThrowAnyException();
    }
  }

  @Nested
  @DisplayName("validateStyleOwnership()")
  class ValidateStyleOwnership {

    private DataSet otherDataSet() {
      DataSet ds = new DataSet();
      ds.setId(UUID.randomUUID());
      ds.setName("other-ds");
      return ds;
    }

    @Test
    @DisplayName(
        "Should throw InvalidInputException when defaultStyle belongs to a different dataset")
    void shouldThrowWhenDefaultStyleFromWrongDataset() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      UUID styleId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      Style style = new Style();
      style.setId(styleId);
      style.setDataSet(otherDataSet());

      LayerInputDTO input = baseInput(dataSetId, tableId);
      input.setDefaultStyleId(styleId);

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(styleRepository.findById(styleId)).thenReturn(Optional.of(style));

      assertThatThrownBy(() -> layerService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .extracting("resourceInfo")
          .isEqualTo("defaultStyleId");
    }

    @Test
    @DisplayName(
        "Should throw InvalidInputException when an alternativeStyle belongs to a different dataset")
    void shouldThrowWhenAlternativeStyleFromWrongDataset() {
      UUID dataSetId = UUID.randomUUID();
      UUID tableId = UUID.randomUUID();
      UUID styleId = UUID.randomUUID();
      DataSet ds = dataSet(dataSetId);

      DataSinkTable table = table(tableId, ds);

      Style style = new Style();
      style.setId(styleId);
      style.setDataSet(otherDataSet());

      LayerInputDTO input = baseInput(dataSetId, tableId);
      input.setAlternativeStyleIds(List.of(styleId));

      Layer entity = new Layer();
      when(layerMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(ds));
      when(dataSinkTableRepository.findById(tableId)).thenReturn(Optional.of(table));
      when(styleRepository.findAllById(List.of(styleId))).thenReturn(List.of(style));

      assertThatThrownBy(() -> layerService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .extracting("resourceInfo")
          .isEqualTo("alternativeStyleIds");
    }
  }

  @Nested
  @DisplayName("validateBboxConsistency()")
  class ValidateBboxConsistency {

    static Stream<Arguments> bboxConsistencyCases() {
      Map<String, Object> bbox = Map.of("minx", -180, "miny", -90, "maxx", 180, "maxy", 90);
      return Stream.of(
          Arguments.of(null, null, false),
          Arguments.of(bbox, bbox, false),
          Arguments.of(bbox, null, true),
          Arguments.of(null, bbox, true));
    }

    @ParameterizedTest(name = "nativeBbox={0}, latLonBbox={1} → shouldThrow={2}")
    @MethodSource("bboxConsistencyCases")
    @DisplayName("Should require both bounding boxes or neither")
    void shouldValidateBboxConsistency(
        Map<String, Object> nativeBbox, Map<String, Object> latLonBbox, boolean shouldThrow) {
      LayerInputDTO input = new LayerInputDTO();
      input.setNativeBoundingBox(nativeBbox);
      input.setLatLonBoundingBox(latLonBbox);
      input.setTableId(UUID.randomUUID());
      input.setLayerName("layer");

      if (shouldThrow) {
        assertThatThrownBy(() -> layerService.preProcessCreateInput(input))
            .isInstanceOf(InvalidInputException.class)
            .hasMessageContaining("latLonBoundingBox");
      } else {
        assertThatCode(() -> layerService.preProcessCreateInput(input)).doesNotThrowAnyException();
      }
    }
  }
}
