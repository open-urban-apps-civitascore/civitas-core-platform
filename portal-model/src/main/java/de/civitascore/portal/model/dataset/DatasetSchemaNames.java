package de.civitascore.portal.model.dataset;

import java.util.UUID;

/**
 * Generates the static name of a dataset: the name of its readable SQL schema (PostGIS views, FROST
 * dataset schema, Trino and the dashboard service). CORE generates it once and sends it to the
 * adapters in the saga payload. This is the only generator in Java; the adapters never derive the
 * name.
 */
public final class DatasetSchemaNames {

  private static final int MAX_LENGTH = 63; // PostgreSQL identifier limit is 63 bytes.
  private static final int SUFFIX_LENGTH = 8;
  private static final int UUID_HEX_LENGTH = 32;

  /** The most UUID characters that {@link #fromDataset(String, UUID, int)} can add. */
  public static final int MAX_EXTRA_UUID_CHARACTERS = UUID_HEX_LENGTH - SUFFIX_LENGTH;

  private DatasetSchemaNames() {}

  /** The static name with the last 8 hex characters of the dataset UUID. */
  public static String fromDataset(String datasetName, UUID datasetId) {
    return fromDataset(datasetName, datasetId, 0);
  }

  /**
   * The static name with more characters of the dataset UUID, for when another dataset already has
   * the shorter name. The extra characters come before the last 8 ones, separated by an underscore,
   * so the name still ends with "_" and 8 hex characters. With all 24 extra characters the name
   * holds the full UUID, so no other dataset can have it.
   *
   * @param extraUuidCharacters 0 to {@link #MAX_EXTRA_UUID_CHARACTERS} UUID characters to add
   */
  public static String fromDataset(String datasetName, UUID datasetId, int extraUuidCharacters) {
    if (datasetName == null || datasetName.isBlank() || datasetId == null) {
      throw new IllegalArgumentException("Dataset name and id are required");
    }
    if (extraUuidCharacters < 0 || extraUuidCharacters > MAX_EXTRA_UUID_CHARACTERS) {
      throw new IllegalArgumentException("Extra UUID characters must be 0 to 24");
    }
    String uuid = datasetId.toString().replace("-", "");
    String suffix = "_" + uuid.substring(UUID_HEX_LENGTH - SUFFIX_LENGTH);
    if (extraUuidCharacters > 0) {
      int end = UUID_HEX_LENGTH - SUFFIX_LENGTH;
      suffix = "_" + uuid.substring(end - extraUuidCharacters, end) + suffix;
    }
    int maxPrefix = MAX_LENGTH - suffix.length();

    StringBuilder normalized = new StringBuilder();
    boolean separator = false;
    for (int index = 0; index < datasetName.length(); index++) {
      char character = datasetName.charAt(index);
      if (character >= 'A' && character <= 'Z') {
        normalized.append((char) (character + ('a' - 'A')));
        separator = false;
      } else if ((character >= 'a' && character <= 'z') || (character >= '0' && character <= '9')) {
        normalized.append(character);
        separator = false;
      } else if (!separator) {
        normalized.append('_');
        separator = true;
      }
    }
    String prefix = normalized.toString().replaceAll("^_+|_+$", "");
    if (prefix.isEmpty()) {
      prefix = "dataset";
    }
    // An identifier must not start with a digit, and PostgreSQL reserves schema names that start
    // with "pg_".
    boolean needsPrefix =
        Character.isDigit(prefix.charAt(0)) || prefix.equals("pg") || prefix.startsWith("pg_");
    int maxPrefixLength = needsPrefix ? maxPrefix - 3 : maxPrefix;
    if (prefix.length() > maxPrefixLength) {
      prefix = prefix.substring(0, maxPrefixLength).replaceAll("_+$", "");
    }
    if (needsPrefix) {
      prefix = "ds_" + prefix;
    }
    return prefix + suffix;
  }
}
