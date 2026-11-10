package de.civitascore.servicegateway.core;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Configuration of the service gateway, prefix {@code gateway}. Each value has the secure default
 * of spec 2649, section 7.
 *
 * @param modules module switch
 * @param opa address and timeout of OPA
 * @param limits request limits
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(Modules modules, Opa opa, Limits limits) {

  private static final Duration DEFAULT_OPA_TIMEOUT = Duration.ofSeconds(2);
  private static final DataSize DEFAULT_BODY_SIZE = DataSize.ofKilobytes(64);
  private static final int DEFAULT_MAX_PAGE_SIZE = 500;

  /** Fills the defaults. */
  public GatewayProperties {
    modules = modules == null ? new Modules(null) : modules;
    opa = opa == null ? new Opa(null, null) : opa;
    limits = limits == null ? new Limits(null, null, null) : limits;
  }

  /**
   * Module switch.
   *
   * @param disabled names of modules in the image that are off; empty by default
   */
  public record Modules(List<String> disabled) {
    /** Fills the default. */
    public Modules {
      disabled = disabled == null ? List.of() : List.copyOf(disabled);
    }
  }

  /**
   * OPA.
   *
   * @param url base address of OPA, for example {@code http://opa:8181}; no default
   * @param timeout timeout of one OPA call; default 2 seconds
   */
  public record Opa(URI url, Duration timeout) {
    /** Fills the default. */
    public Opa {
      timeout = timeout == null ? DEFAULT_OPA_TIMEOUT : timeout;
    }
  }

  /**
   * Request limits.
   *
   * @param bodySize default body size limit of a route; default 64 KB
   * @param maxPageSize maximum page size of a module; default 500
   * @param bufferedBodies bytes for all request bodies that the core holds in memory at the same
   *     time; default a quarter of the maximum heap
   */
  public record Limits(DataSize bodySize, Integer maxPageSize, DataSize bufferedBodies) {
    /** Fills the defaults. */
    public Limits {
      bodySize = bodySize == null ? DEFAULT_BODY_SIZE : bodySize;
      maxPageSize = maxPageSize == null ? DEFAULT_MAX_PAGE_SIZE : maxPageSize;
      bufferedBodies =
          bufferedBodies == null
              ? DataSize.ofBytes(Runtime.getRuntime().maxMemory() / 4)
              : bufferedBodies;
    }
  }
}
