package de.civitascore.servicegateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RouteDescriptorTest {

  @Test
  void builder_whenNothingSet_shouldUseSecureDefaults() {
    RouteDescriptor route = RouteDescriptor.get("/v1/x/items").build();

    assertThat(route.accessMode()).isEqualTo(AccessMode.AUTHENTICATED);
    assertThat(route.cors()).isFalse();
    assertThat(route.errorRenderer()).isNull();
    assertThat(route.bodyLimitBytes()).isEmpty();
    assertThat(route.operation()).isEqualTo(Operation.READ);
  }

  @Test
  void builder_whenPostDeclaredAsReadAndOptional_shouldKeepPostAsARead() {
    RouteDescriptor route = RouteDescriptor.post("/v1/x/search").read().optionalAccess().build();

    assertThat(route.methods()).containsExactly("POST");
    assertThat(route.operation()).isEqualTo(Operation.READ);
    assertThat(route.accessMode()).isEqualTo(AccessMode.OPTIONAL);
  }

  @Test
  void moduleDescriptor_whenNameNotKebabCase_shouldReject() {
    assertThatThrownBy(() -> new ModuleDescriptor("Bad_Name", null, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void pageSize_whenAboveMaximum_shouldClamp() {
    PageLimits limits = () -> 100;

    assertThat(limits.pageSize(5000)).isEqualTo(100);
    assertThat(limits.pageSize(0)).isEqualTo(1);
    assertThat(limits.pageSize(null)).isEqualTo(100);
  }
}
