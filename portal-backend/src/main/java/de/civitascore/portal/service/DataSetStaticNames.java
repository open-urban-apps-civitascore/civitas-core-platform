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

  /** UUID characters that each try adds; the last try holds the full UUID. */
  private static final int[] EXTRA_UUID_CHARACTERS = {
    0, 8, 16, DatasetSchemaNames.MAX_EXTRA_UUID_CHARACTERS
  };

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
            .orElseGet(() -> generate(name, dataSetId, dataSetRepository));
    modelRegistryGateway.ensureDataSetStaticName(manifestLogicalUrn, candidate);
    dataSetRepository.assignStaticName(dataSetId, candidate);
    String stored = dataSetRepository.findStaticName(dataSetId).orElse(candidate);
    if (!stored.equals(candidate)) {
      modelRegistryGateway.ensureDataSetStaticName(manifestLogicalUrn, stored);
    }
    return stored;
  }

  /**
   * Generates a static name that no other dataset has. The static name is the readable schema of
   * the dataset, so two datasets with the same name would share their views. The first try uses the
   * last 8 characters of the dataset UUID; on a conflict each next try adds more characters of the
   * UUID. The last try holds the full UUID, which no other dataset can have. The unique index on
   * the column rejects a name that a concurrent request stores first.
   */
  public static String generate(String name, UUID dataSetId, DataSetRepository dataSetRepository) {
    String candidate = null;
    for (int extra : EXTRA_UUID_CHARACTERS) {
      candidate = DatasetSchemaNames.fromDataset(name, dataSetId, extra);
      if (!dataSetRepository.existsByStaticNameAndIdNot(candidate, dataSetId)) {
        return candidate;
      }
    }
    return candidate;
  }
}
