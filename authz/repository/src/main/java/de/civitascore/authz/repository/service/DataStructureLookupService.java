package de.civitascore.authz.repository.service;

import de.civitascore.authz.repository.data.DataSourceRepository;
import de.civitascore.authz.repository.data.DataStructureVersionRepository;
import de.civitascore.authz.repository.model.dto.DataSourceStructureResponse;
import de.civitascore.authz.repository.model.dto.StructureVersionResponse;
import de.civitascore.portal.model.entity.DataStructureVersion;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service resolving what OPA needs to decide whether a data source write may reference a data
 * structure version: the version the data source is bound to now, and the data structure a version
 * belongs to.
 */
@Service
@RequiredArgsConstructor
public class DataStructureLookupService {

  private final DataSourceRepository dataSourceRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;

  /**
   * @param dataSourceId the data source id
   * @return present with the bound version id (possibly {@code null}) if the data source exists;
   *     empty otherwise
   */
  @Transactional(readOnly = true)
  public Optional<DataSourceStructureResponse> getDataSourceStructureVersion(UUID dataSourceId) {
    return dataSourceRepository
        .findById(dataSourceId)
        .map(
            dataSource -> {
              DataStructureVersion version = dataSource.getDataStructureVersion();
              return new DataSourceStructureResponse(version != null ? version.getId() : null);
            });
  }

  /**
   * @param versionId the data structure version id
   * @return present with the data structure id if the version exists; empty otherwise
   */
  @Transactional(readOnly = true)
  public Optional<StructureVersionResponse> getStructureOfVersion(UUID versionId) {
    return dataStructureVersionRepository
        .findById(versionId)
        .map(version -> new StructureVersionResponse(version.getDataStructure().getId()));
  }
}
