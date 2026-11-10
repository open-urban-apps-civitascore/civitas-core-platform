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
                    List.of(module("evil", RouteDescriptor.get("/health").publicAccess().build())),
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
}
