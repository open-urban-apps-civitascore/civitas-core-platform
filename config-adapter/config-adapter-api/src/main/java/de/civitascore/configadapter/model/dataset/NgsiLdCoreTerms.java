/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * The terms of the NGSI-LD core context v1.9 (W-4).
 *
 * <p>The core context comes last in every context, it is {@code @protected}, and its definitions
 * win. Thus a name that it defines always expands to its core IRI, never to {@code <logical
 * URN>#<name>}. For an attribute such as {@code status}, {@code description} or {@code location}
 * this is the standard NGSI-LD meaning. Some names are members of an NGSI-LD entity or attribute
 * ({@link #isReservedAttributeName(String)}): an attribute with such a name breaks the entity. An
 * entity type must not be a core term at all ({@link #isCoreTerm(String)}).
 */
public final class NgsiLdCoreTerms {

  /** The core context whose terms this class lists. */
  public static final String CORE_CONTEXT =
      "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld";

  private static final String RESOURCE = "ngsi-ld-core-terms-v1.9.txt";

  /**
   * Members of an NGSI-LD entity or attribute (GS CIM 009, entity and attribute data model): an
   * attribute with one of these names cannot be told apart from the member.
   */
  private static final Set<String> RESERVED_ATTRIBUTE_NAMES =
      Set.of(
          "id",
          "type",
          "scope",
          "value",
          "object",
          "objectList",
          "objectType",
          "languageMap",
          "vocab",
          "json",
          "valueList",
          "observedAt",
          "createdAt",
          "modifiedAt",
          "deletedAt",
          "datasetId",
          "instanceId",
          "unitCode",
          "lang",
          "previousValue",
          "previousObject",
          "previousObjectList",
          "previousLanguageMap",
          "previousVocab",
          "previousJson",
          "previousValueList");

  /**
   * Terms of the core context v1.9 that the core context of the broker (Scorpio 6.0.1, {@code
   * V20250913.1__corecontext19.sql}) does not define. A client with the official core context
   * expands such a name to its core IRI, the broker to another IRI, whatever the context of the
   * Data structure says. Thus these names cannot be attribute names (X-6). Check the list again
   * when Scorpio is updated.
   */
  private static final Set<String> NOT_IN_BROKER_CORE =
      Set.of(
          "EntityMap",
          "entityMapLifetime",
          "jsonldContext",
          "lastN",
          "ngsildConformance",
          "splitEntities");

  private static final Set<String> TERMS = load();

  private NgsiLdCoreTerms() {}

  /** Whether the core context defines the name. */
  public static boolean isCoreTerm(String name) {
    return TERMS.contains(name);
  }

  /** Whether the name is a member of an NGSI-LD entity or attribute, so no attribute name. */
  public static boolean isReservedAttributeName(String name) {
    return RESERVED_ATTRIBUTE_NAMES.contains(name);
  }

  /**
   * Whether the core context v1.9 defines the name but the core context of the broker does not, so
   * that client and broker expand it to different IRIs: no attribute name (X-6).
   */
  public static boolean isNotInBrokerCore(String name) {
    return NOT_IN_BROKER_CORE.contains(name);
  }

  private static Set<String> load() {
    try (InputStream in = NgsiLdCoreTerms.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("missing resource " + RESOURCE);
      }
      Set<String> terms = new HashSet<>();
      try (BufferedReader reader =
          new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) {
          String term = line.strip();
          if (!term.isEmpty() && !term.startsWith("#")) {
            terms.add(term);
          }
        }
      }
      return Set.copyOf(terms);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
