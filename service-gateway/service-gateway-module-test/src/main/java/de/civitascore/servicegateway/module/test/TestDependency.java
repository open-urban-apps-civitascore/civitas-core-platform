package de.civitascore.servicegateway.module.test;

import de.civitascore.servicegateway.api.DependencyCheck;

/** A required dependency of the test module that a test can switch off (AC-21). */
public final class TestDependency implements DependencyCheck {

  private volatile boolean up = true;

  /**
   * Switches the dependency on or off.
   *
   * @param value true when it answers
   */
  public void up(boolean value) {
    up = value;
  }

  @Override
  public String name() {
    return "test-db";
  }

  @Override
  public boolean required() {
    return true;
  }

  @Override
  public boolean isUp() {
    return up;
  }
}
