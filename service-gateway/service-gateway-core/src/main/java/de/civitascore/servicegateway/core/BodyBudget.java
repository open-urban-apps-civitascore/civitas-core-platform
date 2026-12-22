package de.civitascore.servicegateway.core;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Upper limit for the request bodies that the core holds in memory at the same time. Virtual
 * threads do not limit the number of parallel requests, and the core buffers each body up to the
 * limit of its route, so without this budget parallel bodies could fill the heap (W-13). A request
 * whose body does not fit gets 503 {@code busy}; requests without a body are not affected.
 */
final class BodyBudget {

  private final long capacity;
  private final AtomicLong used = new AtomicLong();

  /**
   * Creates the budget.
   *
   * @param capacity bytes for all buffered bodies together
   */
  BodyBudget(long capacity) {
    if (capacity <= 0) {
      throw new GatewayStartException("gateway.limits.buffered-bodies must be larger than 0");
    }
    this.capacity = capacity;
  }

  /**
   * Reserves bytes for one body.
   *
   * @param bytes the bytes; 0 always fits
   * @return false when the budget has no room
   */
  boolean reserve(long bytes) {
    if (bytes <= 0) {
      return true;
    }
    while (true) {
      long current = used.get();
      // Compared without an addition, so that a very large value cannot overflow.
      if (bytes > capacity - current) {
        return false;
      }
      if (used.compareAndSet(current, current + bytes)) {
        return true;
      }
    }
  }

  /**
   * Gives back the bytes of a body.
   *
   * @param bytes the bytes of {@link #reserve(long)}
   */
  void release(long bytes) {
    if (bytes > 0) {
      used.addAndGet(-bytes);
    }
  }

  long capacity() {
    return capacity;
  }

  /** Bytes reserved now. */
  long used() {
    return used.get();
  }
}
