package de.civitascore.authz.repository.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.civitascore.authz.repository.data.DataSourceRepository;
import de.civitascore.authz.repository.data.DataStructureVersionRepository;
import de.civitascore.authz.repository.model.dto.DataSourceStructureResponse;
import de.civitascore.authz.repository.model.dto.StructureVersionResponse;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataStructureLookupServiceTest {

  @Mock private DataSourceRepository dataSourceRepository;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;

  @InjectMocks private DataStructureLookupService service;

  private static final UUID DATA_SOURCE_ID = UUID.randomUUID();
  private static final UUID VERSION_ID = UUID.randomUUID();
  private static final UUID STRUCTURE_ID = UUID.randomUUID();

  private static DataStructureVersion version() {
    DataStructure structure = new DataStructure();
    structure.setId(STRUCTURE_ID);
    DataStructureVersion version = new DataStructureVersion();
    version.setId(VERSION_ID);
    version.setDataStructure(structure);
    return version;
  }

  @Nested
  @DisplayName("getDataSourceStructureVersion")
  class GetDataSourceStructureVersion {

    @Test
    @DisplayName("returns empty when the data source does not exist")
    void unknownDataSource() {
      when(dataSourceRepository.findById(DATA_SOURCE_ID)).thenReturn(Optional.empty());

      assertThat(service.getDataSourceStructureVersion(DATA_SOURCE_ID)).isEmpty();
    }

    @Test
    @DisplayName("returns the bound version id")
    void boundVersion() {
      DataSource dataSource = new DataSource();
      dataSource.setDataStructureVersion(version());
      when(dataSourceRepository.findById(DATA_SOURCE_ID)).thenReturn(Optional.of(dataSource));

      Optional<DataSourceStructureResponse> result =
          service.getDataSourceStructureVersion(DATA_SOURCE_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getDataStructureVersionId()).isEqualTo(VERSION_ID);
    }

    @Test
    @DisplayName("returns a null version id when the data source has none")
    void noVersion() {
      when(dataSourceRepository.findById(DATA_SOURCE_ID)).thenReturn(Optional.of(new DataSource()));

      Optional<DataSourceStructureResponse> result =
          service.getDataSourceStructureVersion(DATA_SOURCE_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getDataStructureVersionId()).isNull();
    }
  }

  @Nested
  @DisplayName("getStructureOfVersion")
  class GetStructureOfVersion {

    @Test
    @DisplayName("returns empty when the version does not exist")
    void unknownVersion() {
      when(dataStructureVersionRepository.findById(VERSION_ID)).thenReturn(Optional.empty());

      assertThat(service.getStructureOfVersion(VERSION_ID)).isEmpty();
    }

    @Test
    @DisplayName("returns the data structure of the version")
    void structureOfVersion() {
      when(dataStructureVersionRepository.findById(VERSION_ID)).thenReturn(Optional.of(version()));

      Optional<StructureVersionResponse> result = service.getStructureOfVersion(VERSION_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getDataStructureId()).isEqualTo(STRUCTURE_ID);
    }
  }
}
