package de.civitascore.servicegateway.module.test;

import java.util.UUID;

/**
 * An entry of the test module with its scope and, optionally, its Data pool.
 *
 * @param name the name, "A", "B" or "C"
 * @param scope the scope of the entry
 * @param pool the Data pool of the entry, or {@code null}
 */
public record TestItem(String name, UUID scope, UUID pool) {

  /** Scope of the entry "A". */
  public static final UUID SCOPE_A = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

  /** Scope of the entry "B". */
  public static final UUID SCOPE_B = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

  /** Scope of the entry "C". */
  public static final UUID SCOPE_C = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

  /** Data pool of the entry "B". */
  public static final UUID POOL_B = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
}
