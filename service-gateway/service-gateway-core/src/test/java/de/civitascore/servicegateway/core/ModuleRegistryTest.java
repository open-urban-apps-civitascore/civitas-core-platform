package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleRegistryTest {

  private static ModuleDescriptor module(String name, RouteDescriptor... routes) {
    return new ModuleDescriptor(name, List.of(routes), List.of());
  }

  @Test
  void of_whenNoModule_shouldStopTheStart() {
    assertThatThrownBy(() -> ModuleRegistry.of(List.of(), List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("no module");
  }

  @Test
  void of_whenTwoModulesClaimTheSamePrefix_shouldNameThem() {
    assertThatThrownBy(
            () -> ModuleRegistry.of(List.of(module("search"), module("search")), List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("/v1/search/")
        .hasMessageContaining("'search'");
  }

  @Test
  void of_whenSwitchNamesUnknownModule_shouldNameTheValue() {
    assertThatThrownBy(() -> ModuleRegistry.of(List.of(module("health")), List.of("helth")))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("'helth'");
  }

  @Test
  void of_whenOtherModuleClaimsHealthPath_shouldStopTheStart() {
    assertThatThrownBy(
            () ->
                ModuleRegistry.of(
                    List.of(
                        module("evil", RouteDescriptor.get("/health").optionalAccess().build())),
                    List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("reserved path /health");
  }

  @Test
  void of_whenRouteOutsidePrefix_shouldStopTheStart() {
    assertThatThrownBy(
            () ->
                ModuleRegistry.of(
                    List.of(module("search", RouteDescriptor.get("/v1/other/x").build())),
                    List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("outside its prefix /v1/search/");
  }

  @Test
  void of_whenModuleSwitchedOff_shouldListItAsOff() {
    ModuleRegistry registry =
        ModuleRegistry.of(List.of(module("health"), module("search")), List.of(" search "));

    assertThat(registry.activeNames()).containsExactly("health");
    assertThat(registry.isDisabled("search")).isTrue();
  }

  @Test
  void of_whenADeleteIsDeclaredAsARead_shouldFail() {
    RouteDescriptor route =
        new RouteDescriptor(
            "/v1/x/items",
            java.util.Set.of("DELETE"),
            de.civitascore.servicegateway.api.Operation.READ,
            de.civitascore.servicegateway.api.AccessMode.OPTIONAL,
            java.util.OptionalLong.empty(),
            false,
            null);

    assertThatThrownBy(
            () ->
                ModuleRegistry.of(
                    java.util.List.of(new ModuleDescriptor("x", java.util.List.of(route), null)),
                    java.util.List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("only GET, HEAD and POST can be a read");
  }

  // X6-1: GET and HEAD are always a read
  @Test
  void of_whenAGetIsDeclaredAsAWrite_shouldFail() {
    RouteDescriptor route =
        new RouteDescriptor(
            "/v1/x/items",
            java.util.Set.of("GET"),
            de.civitascore.servicegateway.api.Operation.WRITE,
            de.civitascore.servicegateway.api.AccessMode.AUTHENTICATED,
            java.util.OptionalLong.empty(),
            false,
            null);

    assertThatThrownBy(
            () ->
                ModuleRegistry.of(
                    java.util.List.of(new ModuleDescriptor("x", java.util.List.of(route), null)),
                    java.util.List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("GET and HEAD are always a read");
  }

  @Test
  void of_whenABodyLimitIsNotPositive_shouldFail() {
    RouteDescriptor route = RouteDescriptor.post("/v1/x/items").bodyLimitBytes(0).build();

    assertThatThrownBy(
            () ->
                ModuleRegistry.of(
                    java.util.List.of(new ModuleDescriptor("x", java.util.List.of(route), null)),
                    java.util.List.of()))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("body limit");
  }
}
