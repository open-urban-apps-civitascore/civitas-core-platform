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
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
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
    properties.put("ngsild.context.store.url", " http://civitas-context-backend:8081/ ");
    properties.put("ngsild.context.store.username", " ngsild ");
    properties.put("ngsild.context.store.password", " pass word ");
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

  /**
   * T-4: without an own value the adapter uses the internal context base of the routes, so that the
   * two values cannot differ (the Helm deployment sets only the APISIX value).
   */
  @Test
  void usesTheContextBaseOfTheRoutesWithoutAnOwnValue() {
    Map<String, String> properties = properties();
    properties.remove("ngsild.context.internal.base");
    properties.put(
        "apisix.ngsild.context.internal.base",
        "http://apisix-gateway.apisix.svc.cluster.local/v1/contexts/");

    assertEquals(
        "http://apisix-gateway.apisix.svc.cluster.local/v1/contexts",
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).contextInternalBase());
  }

  @Test
  void prefersTheOwnContextBase() {
    Map<String, String> properties = properties();
    properties.put("apisix.ngsild.context.internal.base", "http://other/v1/contexts");

    assertEquals(
        "http://civitas-portal-backend:8089/v1/contexts",
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).contextInternalBase());
  }

  @Test
  void requiresTheInternalContextBase() {
    Map<String, String> properties = properties();
    properties.remove("ngsild.context.internal.base");
    properties.put("apisix.ngsild.context.internal.base", " ");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)));
    assertTrue(e.getMessage().contains("ngsild.context.internal.base"));
  }

  /** D-e (R-42): the history is on by default, as in the Helm chart and the plugin. */
  @Test
  void historyIsOnByDefault() {
    assertTrue(NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties())).historyEnabled());
  }

  @Test
  void readsTheHistorySwitch() {
    Map<String, String> properties = properties();
    properties.put("ngsild.history.enabled", " false ");

    assertFalse(NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).historyEnabled());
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
  void readsTheContextStore() {
    NgsiLdSettings.ContextStore store =
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties())).contextStore();

    assertEquals("http://civitas-context-backend:8081", store.url());
    assertEquals("ngsild", store.username());
    assertEquals(" pass word ", store.password(), "a password is used as it is");
  }

  @Test
  void neverShowsTheContextStorePassword() {
    NgsiLdSettings settings = NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties()));

    assertFalse(settings.toString().contains("pass word"), settings.toString());
    assertTrue(settings.toString().contains("password=***"), settings.toString());
  }

  /** No default credentials: each value of the write listener is required (C12). */
  @Test
  void requiresTheContextStoreUrlAndCredentials() {
    for (String key :
        java.util.List.of(
            "ngsild.context.store.url",
            "ngsild.context.store.username",
            "ngsild.context.store.password")) {
      Map<String, String> properties = properties();
      properties.put(key, " ");

      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)),
              key);
      assertTrue(e.getMessage().contains(key), e.getMessage());
      assertFalse(e instanceof AdapterDisabledException, "a missing property is an error");
    }
  }

  /** D17: RECONCILE keeps young folders for five minutes unless the Operator sets another value. */
  @Test
  void reconcileGrace_whenMissing_isFiveMinutes() {
    assertEquals(
        Duration.ofMinutes(5),
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties())).contextReconcileGrace());
  }

  @Test
  void reconcileGrace_whenSet_isReadAsIsoDuration() {
    Map<String, String> properties = properties();
    properties.put("ngsild.context.reconcile.grace", " PT15M ");

    assertEquals(
        Duration.ofMinutes(15),
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).contextReconcileGrace());
  }

  @Test
  void reconcileGrace_whenZero_isAccepted() {
    Map<String, String> properties = properties();
    properties.put("ngsild.context.reconcile.grace", "PT0S");

    assertEquals(
        Duration.ZERO,
        NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)).contextReconcileGrace());
  }

  @Test
  void reconcileGrace_whenInvalidOrNegative_failsAtStartWithTheKey() {
    for (String value : List.of("5m", "300", "-PT5M")) {
      Map<String, String> properties = properties();
      properties.put("ngsild.context.reconcile.grace", value);

      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> NgsiLdSettings.from(NgsiLdSagaHandlerTest.config(properties)),
              value);
      assertTrue(e.getMessage().contains("ngsild.context.reconcile.grace"), e.getMessage());
      assertFalse(e instanceof AdapterDisabledException, "an invalid property is an error");
    }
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
