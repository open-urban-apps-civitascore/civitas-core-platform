package de.civitascore.portal.service.initializer;

import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSetRepository.StaticNameCandidate;
import de.civitascore.portal.service.DataSetStaticNames;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Gives every dataset from before the static name its static name, generated from its current name,
 * and writes it into the dataset's Model Forge manifest.
 *
 * <p>It runs on every start and does nothing when all datasets have a static name. A dataset that
 * fails does not stop the start: it is logged and tried again on the next start or with its next
 * saga.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(DataSetStaticNameBackfill.ORDER)
public class DataSetStaticNameBackfill implements ApplicationRunner {

  static final int ORDER = 120;

  private final DataSetRepository dataSetRepository;
  private final DataSetStaticNames dataSetStaticNames;

  @Override
  public void run(ApplicationArguments args) {
    List<StaticNameCandidate> candidates = dataSetRepository.findWithoutStaticName();
    int assigned = 0;
    for (StaticNameCandidate candidate : candidates) {
      if (candidate.getName() == null || candidate.getName().isBlank()) {
        continue;
      }
      try {
        dataSetStaticNames.assign(
            candidate.getId(), candidate.getName(), candidate.getManifestLogicalUrn());
        assigned++;
      } catch (RuntimeException e) {
        log.warn("Could not assign the static name of dataset {}", candidate.getId(), e);
      }
    }
    if (assigned > 0) {
      log.info("Assigned the static name of {} dataset(s)", assigned);
    }
  }
}
