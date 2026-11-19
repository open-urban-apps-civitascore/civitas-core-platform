package de.civitascore.portal.service;

import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gives every data structure a version and every version a model, as create does for new ones. A
 * data structure without a version gets 1.0.0; a version without a model gets an empty one,
 * numbered as the next major in the order the versions were created.
 *
 * <p>It runs on every start and writes only what is missing. The registry assigns the numbers, so
 * this cannot be a Flyway migration.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(DataStructureModelBackfill.ORDER)
public class DataStructureModelBackfill implements ApplicationRunner {

  static final int ORDER = 120;

  private final DataStructureRepository dataStructureRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final DataStructureVersionService dataStructureVersionService;

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    // The queries below run after the lock, so a second instance sees what the first committed.
    dataStructureRepository.lockForModelBackfill();
    List<DataStructureVersion> withoutModel =
        dataStructureVersionRepository.findAllByModelUrnIsNullOrderByCreatedAtAsc();
    withoutModel.forEach(dataStructureVersionService::addEmptyModel);
    List<DataStructure> withoutVersion =
        dataStructureRepository.findAllByDataStructureVersionsIsEmpty();
    withoutVersion.forEach(dataStructureVersionService::addFirstVersion);
    if (!withoutModel.isEmpty() || !withoutVersion.isEmpty()) {
      log.info(
          "Gave {} data structure version(s) an empty model and {} data structure(s) version 1.0.0",
          withoutModel.size(),
          withoutVersion.size());
    }
  }
}
