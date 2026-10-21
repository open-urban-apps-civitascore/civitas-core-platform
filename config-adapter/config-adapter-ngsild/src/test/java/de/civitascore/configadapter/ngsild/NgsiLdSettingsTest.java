/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AdapterDisabledException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NgsiLdSettingsTest {

  private static Map<String, String> properties() {
    Map<String, String> properties = new HashMap<>();
    properties.put("ngsild.scorpio.url", " http://civitas-scorpio:9090/ ");
    properties.put(
        "ngsild.authz.user-context.url", "http://authz-repository:8091/api/v1/user-context/");
    properties.put(
        "ngsild.portal.dataset-state.url", "http://authz-repository:8091/api/v1/dataset-pool");
    properties.put(
        "ngsild.context.internal.base", "http://civitas-portal-backend:8089/v1/contexts/");
    return properties;
  }

  @Test
  void readsAndTrimsTheUrls() {
    NgsiLdSettings settings = NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties()));

    assertEquals("http://civitas-scorpio:9090", settings.scorpioUrl());
    assertEquals("http://authz-repository:8091/api/v1/user-context", settings.userContextUrl());
    assertEquals("http://authz-repository:8091/api/v1/dataset-pool", settings.datasetStateUrl());
    assertEquals("http://civitas-portal-backend:8089/v1/contexts", settings.contextInternalBase());
  }

  @Test
  void requiresTheInternalContextBase() {
    Map<String, String> properties = properties();
    properties.remove("ngsild.context.internal.base");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)));
    assertTrue(e.getMessage().contains("ngsild.context.internal.base"));
  }

  @Test
  void historyIsOffByDefault() {
    assertFalse(NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties())).historyEnabled());
  }

  @Test
  void readsTheHistorySwitch() {
    Map<String, String> properties = properties();
    properties.put("ngsild.history.enabled", " true ");

    assertTrue(NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).historyEnabled());
  }

  @Test
  void blankScorpioUrlSwitchesTheAdapterOff() {
    Map<String, String> properties = properties();
    properties.put("ngsild.scorpio.url", " ");

    AdapterDisabledException e =
        assertThrows(
            AdapterDisabledException.class,
            () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)));
    assertTrue(e.getMessage().contains("off"));
  }

  @Test
  void requiresTheAuthzUrls() {
    Map<String, String> properties = properties();
    properties.remove("ngsild.portal.dataset-state.url");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)));
    assertTrue(e.getMessage().contains("ngsild.portal.dataset-state.url"));
    assertFalse(e instanceof AdapterDisabledException, "a missing property is an error");
  }
}
