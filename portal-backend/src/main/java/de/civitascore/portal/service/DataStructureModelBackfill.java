package de.civitascore.portal.service;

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
 * Gives every data structure version without a model an empty one, as create does for new ones,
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
    if (!withoutModel.isEmpty()) {
      log.info("Gave {} data structure version(s) an empty model", withoutModel.size());
    }
  }
}
