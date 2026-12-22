package de.civitascore.servicegateway.module.test;

import java.util.concurrent.atomic.AtomicInteger;

/** Counts the calls of the module code, so a test sees that the core did not call it. */
public class TestModuleCalls {

  private final AtomicInteger count = new AtomicInteger();

  void called() {
    count.incrementAndGet();
  }

  /**
   * Number of calls.
   *
   * @return calls since the last reset
   */
  public int count() {
    return count.get();
  }

  /** Sets the count to 0. */
  public void reset() {
    count.set(0);
  }
}
