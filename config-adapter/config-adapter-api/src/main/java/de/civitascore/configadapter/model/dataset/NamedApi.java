/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;

/**
 * A named API endpoint exposed by a dataset (per concept #1379, #1383, and #1384, ADR #1362).
 *
 * <p>This record is the saga-contract shape: the fields for the APISIX route and, for an {@code
 * OWS} API, the WMS service title and abstract.
 *
 * <p>{@code slug} is the URL segment in the public route {@code /v1/datasets/{datasetId}/{slug}}.
 * {@code standard} carries the API standard per ADR #1362 (controlled vocabulary {@code WFS}/{@code
 * WMS}/{@code STA}/{@code CUSTOM}). It is a {@code String}, not a Java enum, on purpose (#1309):
 * the set may grow and {@code CUSTOM} is free-form, so config-adapter accepts <b>any</b> value for
 * forward compatibility — an unknown standard must deserialize cleanly so an adapter can ignore or
 * diagnose it rather than the whole event failing to parse. Portal-backend validates against the
 * known set.
 *
 * <p>Validation constraints (enforced by portal-backend, not this record):
 *
 * <ul>
 *   <li>{@code slug} matches {@code ^[a-z0-9]([a-z0-9-]*[a-z0-9])?$}, max 32 characters
 *   <li>{@code slug} unique within a dataset
 *   <li>{@code slug} and {@code standard} immutable once the dataset reaches AVAILABLE
 * </ul>
 *
 * @param slug URL slug used in the public route (e.g. "traffic")
 * @param standard API standard string (e.g. "STA"); any value accepted for forward compatibility
 * @param version optional standard version (e.g. "1.1" for STA); nullable
 * @param name display name of the API; nullable, absent from an older producer
 * @param description optional description of the API; nullable
 * @param subscriptionsEnabled the switch "Enable subscriptions" of an {@code NGSI_LD} API (AC-55,
 *     AC-56): true lets clients create and change subscriptions through the API. Absent in an older
 *     payload → false, the secure default. Other standards ignore it
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NamedApi(
    String slug,
    String standard,
    String version,
    String name,
    String description,
    boolean subscriptionsEnabled) {

  /** The JSON name of {@link #subscriptionsEnabled()} in a {@code namedApis} entry. */
  public static final String SUBSCRIPTIONS_ENABLED = "subscriptionsEnabled";

  /**
   * Reads {@link #subscriptionsEnabled()} from a raw {@code namedApis} entry of a saga payload.
   * Only the JSON value {@code true} turns the switch on; an absent, null or other value is false.
   */
  public static boolean subscriptionsEnabled(Map<?, ?> namedApi) {
    return Boolean.TRUE.equals(namedApi.get(SUBSCRIPTIONS_ENABLED));
  }
}
