package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.GatewayStatus;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AC-4: status of the gateway from the dependencies of the modules. */
class DefaultGatewayStatusTest {

  @Test
  void check_whenRequiredDependencyDown_shouldBeDownAndNotReady() {
    DefaultGatewayStatus status = status(check("cache", false, true), check("db", true, false));

    GatewayStatus.Snapshot snapshot = status.check();

    assertThat(snapshot.status()).isEqualTo(GatewayStatus.Status.DOWN);
    assertThat(snapshot.dependencies())
        .containsEntry("cache", GatewayStatus.Status.UP)
        .containsEntry("db", GatewayStatus.Status.DOWN);
    assertThat(status.requiredUp()).isFalse();
  }

  @Test
  void check_whenOnlyOptionalDependencyDown_shouldBeDegradedAndReady() {
    DefaultGatewayStatus status = status(check("cache", false, false), check("db", true, true));

    assertThat(status.check().status()).isEqualTo(GatewayStatus.Status.DEGRADED);
    assertThat(status.requiredUp()).isTrue();
  }

  @Test
  void check_whenCheckThrows_shouldCountAsDown() {
    DependencyCheck broken =
        new DependencyCheck() {
          @Override
          public String name() {
            return "db";
          }

          @Override
          public boolean required() {
            return true;
          }

          @Override
          public boolean isUp() {
            throw new IllegalStateException("no connection");
          }
        };

    DefaultGatewayStatus status = status(check("cache", false, true), broken);

    assertThat(status.check().status()).isEqualTo(GatewayStatus.Status.DOWN);
    assertThat(status.requiredUp()).isFalse();
  }

  @Test
  void check_whenTwoChecksShareANameAndOneIsDown_shouldShowTheNameDown() {
    // The check that is down comes first: a later check with the same name must not hide it.
    DefaultGatewayStatus status = status(check("db", true, false), check("db", false, true));

    GatewayStatus.Snapshot snapshot = status.check();

    assertThat(snapshot.status()).isEqualTo(GatewayStatus.Status.DOWN);
    assertThat(snapshot.dependencies()).containsExactly(Map.entry("db", GatewayStatus.Status.DOWN));
  }

  private static DefaultGatewayStatus status(DependencyCheck optional, DependencyCheck required) {
    ModuleRegistry registry =
        ModuleRegistry.of(
            List.of(
                new ModuleDescriptor(
                    "health",
                    List.of(RouteDescriptor.get("/health").optionalAccess().build()),
                    List.of(optional, required))),
            List.of());
    return new DefaultGatewayStatus(registry);
  }

  private static DependencyCheck check(String name, boolean required, boolean up) {
    return new DependencyCheck() {
      @Override
      public String name() {
        return name;
      }

      @Override
      public boolean required() {
        return required;
      }

      @Override
      public boolean isUp() {
        return up;
      }
    };
  }
}
