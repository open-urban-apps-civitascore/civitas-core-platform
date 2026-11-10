package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.GatewayStatus;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AC-4 and AC-5: status of the gateway from OPA and the dependencies of the modules. */
class DefaultGatewayStatusTest {

  @Test
  void check_whenRequiredDependencyDown_shouldBeDownAndNotReady() {
    DefaultGatewayStatus status = status(check("opa", false, true), check("db", true, false));

    GatewayStatus.Snapshot snapshot = status.check();

    assertThat(snapshot.status()).isEqualTo(GatewayStatus.Status.DOWN);
    assertThat(snapshot.dependencies())
        .containsEntry("opa", GatewayStatus.Status.UP)
        .containsEntry("db", GatewayStatus.Status.DOWN);
    assertThat(status.requiredUp()).isFalse();
  }

  @Test
  void check_whenOnlyOpaDown_shouldBeDegradedAndReady() {
    DefaultGatewayStatus status = status(check("opa", false, false), check("db", true, true));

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

    DefaultGatewayStatus status = status(check("opa", false, true), broken);

    assertThat(status.check().status()).isEqualTo(GatewayStatus.Status.DOWN);
    assertThat(status.requiredUp()).isFalse();
  }

  private static DefaultGatewayStatus status(DependencyCheck opa, DependencyCheck moduleCheck) {
    ModuleRegistry registry =
        ModuleRegistry.of(
            List.of(
                new ModuleDescriptor(
                    "health",
                    List.of(RouteDescriptor.get("/health").publicAccess().build()),
                    List.of(moduleCheck))),
            List.of());
    return new DefaultGatewayStatus(opa, registry);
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
