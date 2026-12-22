package de.civitascore.portal.model.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Golden vectors for the static name of a dataset (its readable SQL schema). Only CORE generates
 * the name with this class; the adapters and the FROST views read it from what CORE sends.
 */
class DatasetSchemaNamesTest {

  private static final UUID DATASET_ID = UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388");

  @Test
  void producesTheSharedGoldenNames() {
    Map<String, String> expected = new LinkedHashMap<>();
    expected.put("Temperature Readings", "temperature_readings_eb3b8388");
    expected.put("Bäume & Sträucher", "b_ume_str_ucher_eb3b8388");
    expected.put("2024 Verkehr", "ds_2024_verkehr_eb3b8388");
    expected.put("PG Daten", "ds_pg_daten_eb3b8388");
    expected.put("PG", "ds_pg_eb3b8388");
    expected.put("PGDaten", "pgdaten_eb3b8388");
    expected.put("!!!", "dataset_eb3b8388");
    expected.put("Luft-Qualität__Messung_", "luft_qualit_t_messung_eb3b8388");
    expected.put("a".repeat(60), "a".repeat(54) + "_eb3b8388");

    expected.forEach((name, schema) ->
        assertEquals(schema, DatasetSchemaNames.fromDataset(name, DATASET_ID), name));
  }

  @Test
  void namesFitIntoAPostgresIdentifier() {
    assertEquals(63, DatasetSchemaNames.fromDataset("a".repeat(200), DATASET_ID).length());
    assertEquals(63, DatasetSchemaNames.fromDataset("1".repeat(200), DATASET_ID).length());
    assertEquals(63, DatasetSchemaNames.fromDataset("pg " + "a".repeat(200), DATASET_ID).length());
  }

  @Test
  void fromDataset_extraUuidCharacters_addsThemBeforeTheLastEight() {
    assertEquals(
        "temperature_readings_becc1538_eb3b8388",
        DatasetSchemaNames.fromDataset("Temperature Readings", DATASET_ID, 8));
    assertEquals(
        "temperature_readings_5b3f742890044b76becc1538_eb3b8388",
        DatasetSchemaNames.fromDataset("Temperature Readings", DATASET_ID, 24));
  }

  @Test
  void fromDataset_extraUuidCharacters_staysAValidPostgresIdentifier() {
    for (int extra : new int[] {0, 8, 16, 24}) {
      String name = DatasetSchemaNames.fromDataset("1".repeat(200), DATASET_ID, extra);
      assertEquals(63, name.length(), name);
      assertTrue(name.matches("^[a-z][a-z0-9_]*_[0-9a-f]{8}$"), name);
    }
  }

  @Test
  void fromDataset_tooManyExtraUuidCharacters_throws() {
    assertThrows(
        IllegalArgumentException.class,
        () -> DatasetSchemaNames.fromDataset("Temperature Readings", DATASET_ID, 25));
  }
}
