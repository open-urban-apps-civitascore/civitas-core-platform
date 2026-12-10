package de.civitascore.portal.service.initializer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSetRepository.StaticNameCandidate;
import de.civitascore.portal.service.DataSetStaticNames;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataSetStaticNameBackfill")
class DataSetStaticNameBackfillTest {

  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataSetStaticNames dataSetStaticNames;

  @InjectMocks private DataSetStaticNameBackfill backfill;

  private static StaticNameCandidate candidate(UUID id, String name, String manifest) {
    return new StaticNameCandidate() {
      @Override
      public UUID getId() {
        return id;
      }

      @Override
      public String getName() {
        return name;
      }

      @Override
      public String getManifestLogicalUrn() {
        return manifest;
      }
    };
  }

  @Test
  @DisplayName("assigns the name of every dataset without one and continues after a failure")
  void assignsEveryDatasetAndContinuesAfterAFailure() {
    UUID failing = UUID.randomUUID();
    UUID working = UUID.randomUUID();
    when(dataSetRepository.findWithoutStaticName())
        .thenReturn(
            List.of(candidate(failing, "First", "urn:a"), candidate(working, "Second", "urn:b")));
    when(dataSetStaticNames.assign(failing, "First", "urn:a"))
        .thenThrow(new IllegalStateException("registry down"));

    backfill.run(null);

    verify(dataSetStaticNames).assign(working, "Second", "urn:b");
  }

  @Test
  @DisplayName("skips a dataset without a name")
  void skipsADatasetWithoutAName() {
    when(dataSetRepository.findWithoutStaticName())
        .thenReturn(List.of(candidate(UUID.randomUUID(), " ", "urn:a")));

    backfill.run(null);

    verify(dataSetStaticNames, never()).assign(any(), any(), any());
  }
}
