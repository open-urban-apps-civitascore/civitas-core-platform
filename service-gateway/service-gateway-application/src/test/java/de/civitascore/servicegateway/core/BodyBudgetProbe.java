package de.civitascore.servicegateway.core;

import java.time.Duration;
import org.springframework.context.ApplicationContext;

/**
 * Test helper in the package of the core: it reads the body budget of a running gateway, so that a
 * test can wait for a reservation instead of a fixed time.
 */
public final class BodyBudgetProbe {

  private BodyBudgetProbe() {}

  /**
   * Waits until the body budget has no room left.
   *
   * @param context the running gateway
   * @param timeout the longest wait
   * @throws AssertionError when the budget is not full before the timeout
   */
  public static void awaitFull(ApplicationContext context, Duration timeout) {
    BodyBudget budget = context.getBean(BodyBudget.class);
    long deadline = System.nanoTime() + timeout.toNanos();
    while (budget.used() < budget.capacity()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError(
            "The body budget is not full after " + timeout + ": " + budget.used() + " bytes used");
      }
      try {
        Thread.sleep(10);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError("Interrupted while waiting for the body budget", e);
      }
    }
  }
}
