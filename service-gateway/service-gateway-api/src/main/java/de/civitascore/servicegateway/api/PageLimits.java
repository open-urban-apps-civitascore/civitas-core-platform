package de.civitascore.servicegateway.api;

/** Maximum page size that the core gives every module. A module cannot exceed it. */
public interface PageLimits {

  /**
   * Maximum page size.
   *
   * @return the configured maximum
   */
  int maxPageSize();

  /**
   * Gives the page size to use for a request.
   *
   * @param requested page size from the request, or {@code null} when none was given
   * @return the requested size, at least 1 and at most {@link #maxPageSize()}; the maximum when
   *     none was given
   */
  default int pageSize(Integer requested) {
    if (requested == null) {
      return maxPageSize();
    }
    return Math.max(1, Math.min(requested, maxPageSize()));
  }
}
