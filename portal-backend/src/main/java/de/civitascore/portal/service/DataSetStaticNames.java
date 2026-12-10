package de.civitascore.portal.service;

import de.civitascore.portal.model.dataset.DatasetSchemaNames;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSetRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Gives a dataset its static name: the name of its readable SQL schema (PostGIS views, FROST
 * dataset schema, Trino and the dashboard service). CORE generates it once and then keeps it, also
 * after a rename of the dataset. It is stored on the dataset and in its Model Forge manifest.
 */
@Service
@RequiredArgsConstructor
public class DataSetStaticNames {

  private final DataSetRepository dataSetRepository;
  private final ModelRegistryGateway modelRegistryGateway;

  /**
   * Stores the static name of a dataset that has none yet, generated from its current name. A name
   * that is already stored wins, so concurrent callers cannot store two different names.
   *
   * <p>The manifest is written before the column. When the manifest write fails, the column stays
   * empty and the next call (saga or start of the backend) tries again.
   *
   * @return the stored static name
   */
  public String assign(UUID dataSetId, String name, String manifestLogicalUrn) {
    String candidate =
        dataSetRepository
            .findStaticName(dataSetId)
            .orElseGet(() -> DatasetSchemaNames.fromDataset(name, dataSetId));
    modelRegistryGateway.ensureDataSetStaticName(manifestLogicalUrn, candidate);
    dataSetRepository.assignStaticName(dataSetId, candidate);
    String stored = dataSetRepository.findStaticName(dataSetId).orElse(candidate);
    if (!stored.equals(candidate)) {
      modelRegistryGateway.ensureDataSetStaticName(manifestLogicalUrn, stored);
    }
    return stored;
  }
}
