package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.Operation;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RouteTableTest {

  private static final long LIMIT = 1000;

  private static ModuleRegistry registry(RouteDescriptor... routes) {
    return ModuleRegistry.of(
        List.of(new ModuleDescriptor("x", List.of(routes), List.of())), List.of());
  }

  private static RouteTable.Mapping mapping(String path, String... methods) {
    return new RouteTable.Mapping(path, Set.of(methods), "handler");
  }

  @Test
  void build_whenMappingNotDeclared_shouldNeedACallerAndTakeTheOperationFromTheMethod() {
    RouteTable table =
        RouteTable.build(registry(), List.of(mapping("/v1/x/items", "GET", "POST")), LIMIT);

    ResolvedRoute route = table.match("/v1/x/items");
    assertThat(route.accessMode()).isEqualTo(AccessMode.AUTHENTICATED);
    assertThat(route.operation("GET")).isEqualTo(Operation.READ);
    assertThat(route.operation("POST")).isEqualTo(Operation.WRITE);
    assertThat(route.bodyLimitBytes()).isEqualTo(LIMIT);
    assertThat(route.cors()).isNull();
  }

  // AC-13: CORS stays off on a route that allows it while the module has no origins
  @Test
  void build_whenRouteAllowsCorsAndModuleHasNoOrigins_shouldHaveNoCors() {
    ModuleRegistry registry = registry(RouteDescriptor.get("/v1/x/a").cors().build());
    RouteTable table = RouteTable.build(registry, List.of(mapping("/v1/x/a", "GET")), LIMIT);
    assertThat(table.match("/v1/x/a").cors()).isNull();
  }

  @Test
  void build_whenMappingBelongsToNoModule_shouldStopTheStart() {
    assertThatThrownBy(
            () -> RouteTable.build(registry(), List.of(mapping("/v1/other/a", "GET")), LIMIT))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("belongs to no module");
  }

  @Test
  void build_whenControllerMapsUndeclaredMethod_shouldStopTheStart() {
    ModuleRegistry registry = registry(RouteDescriptor.get("/v1/x/a").build());

    assertThatThrownBy(
            () -> RouteTable.build(registry, List.of(mapping("/v1/x/a", "GET", "DELETE")), LIMIT))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("[GET]");
  }

  @Test
  void build_whenDeclaredRouteHasNoController_shouldStopTheStart() {
    ModuleRegistry registry = registry(RouteDescriptor.get("/v1/x/a").build());

    assertThatThrownBy(() -> RouteTable.build(registry, List.of(), LIMIT))
        .isInstanceOf(GatewayStartException.class)
        .hasMessageContaining("no controller maps it");
  }

  @Test
  void match_whenTwoPatternsMatch_shouldTakeTheMostSpecific() {
    ModuleRegistry registry =
        registry(RouteDescriptor.get("/v1/x/items/new").optionalAccess().build());

    RouteTable table =
        RouteTable.build(
            registry,
            List.of(mapping("/v1/x/items/{id}", "GET"), mapping("/v1/x/items/new", "GET")),
            LIMIT);

    assertThat(table.match("/v1/x/items/new").accessMode()).isEqualTo(AccessMode.OPTIONAL);
    assertThat(table.match("/v1/x/items/7").accessMode()).isEqualTo(AccessMode.AUTHENTICATED);
    assertThat(table.match("/v1/y")).isNull();
  }

  @Test
  void allows_whenGetIsAllowed_shouldAllowHead() {
    RouteTable table = RouteTable.build(registry(), List.of(mapping("/v1/x/a", "GET")), LIMIT);

    assertThat(table.match("/v1/x/a").allows("HEAD")).isTrue();
    assertThat(table.match("/v1/x/a").allows("POST")).isFalse();
  }
}
