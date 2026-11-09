/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An absolute http(s) URL of a notification target or an allowlist entry, parsed like the gateway
 * plugin does: no user information, no encoded characters in the host, no characters outside ASCII.
 *
 * @param port the port of the URL, or null without one
 * @param path the path without query and fragment, {@code /} when empty
 */
record NotificationUrl(String scheme, String host, Integer port, String path) {

  private static final int MAX_LENGTH = 2048;
  private static final int MAX_PORT = 65_535;
  private static final int MAX_PORT_DIGITS = 5;
  private static final String IPV6_START = "[";
  private static final Map<String, Integer> DEFAULT_PORTS = Map.of("http", 80, "https", 443);
  private static final Pattern SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$");
  private static final Pattern IPV6_AUTHORITY = Pattern.compile("^(\\[[^\\]]+\\])(.*)$");
  private static final Pattern PORT_SUFFIX = Pattern.compile("^:(\\d+)$");
  private static final Pattern HOST_AND_PORT = Pattern.compile("^([^:]*):(\\d+)$");
  private static final Pattern HOST = Pattern.compile("^[a-z0-9.-]+$");
  private static final Pattern WILDCARD_HOST = Pattern.compile("^[a-z0-9.*-]+$");
  private static final Pattern TRAVERSAL =
      Pattern.compile("/\\.\\.?/|/\\.\\.?$|\\.\\.|%2[ef]|%5c|\\\\");

  /**
   * Parses a URL; {@code wildcard} permits {@code *} in the host (allowlist entries).
   *
   * @return empty for a URL of a wrong form
   */
  static Optional<NotificationUrl> parse(String value, boolean wildcard) {
    if (value == null || value.length() > MAX_LENGTH || hasForbiddenCharacter(value)) {
      return Optional.empty();
    }
    Matcher schemeMatcher = SCHEME.matcher(value);
    if (!schemeMatcher.matches()) {
      return Optional.empty();
    }
    String scheme = schemeMatcher.group(1).toLowerCase(Locale.ROOT);
    if (!DEFAULT_PORTS.containsKey(scheme)) {
      return Optional.empty();
    }
    String rest = schemeMatcher.group(2);
    int authorityEnd = indexOfAny(rest, "/?#");
    String path = rest.substring(authorityEnd);
    String pathOnly = path.substring(0, indexOfAny(path, "?#"));
    return authority(rest.substring(0, authorityEnd), wildcard)
        .map(
            authority ->
                new NotificationUrl(
                    scheme,
                    authority.host(),
                    authority.port(),
                    pathOnly.isEmpty() ? "/" : pathOnly));
  }

  /** The port, or the default port of the scheme. */
  int effectivePort() {
    return port != null ? port : DEFAULT_PORTS.get(scheme);
  }

  /** Whether the port is absent or the default port of the scheme. */
  boolean defaultPort() {
    return port == null || port.equals(DEFAULT_PORTS.get(scheme));
  }

  /** The labels of the host; an IPv6 address is one label. */
  List<String> labels() {
    return Arrays.asList(host.split("\\.", -1));
  }

  /** Whether the path has a traversal, encoded dots or slashes, or a backslash. */
  boolean hasTraversal() {
    return TRAVERSAL.matcher(path.toLowerCase(Locale.ROOT)).find();
  }

  private record Authority(String host, Integer port) {}

  private static Optional<Authority> authority(String authority, boolean wildcard) {
    if (authority.indexOf('@') >= 0 || authority.indexOf('%') >= 0) {
      return Optional.empty();
    }
    Optional<String[]> hostAndPort =
        authority.startsWith(IPV6_START) ? ipv6(authority) : hostAndPort(authority);
    return hostAndPort.flatMap(
        parts -> {
          String host = parts[0].toLowerCase(Locale.ROOT);
          Integer port = parts[1] != null ? parsePort(parts[1]) : null;
          boolean portValid = parts[1] == null || port != null;
          return validHost(host, wildcard) && portValid
              ? Optional.of(new Authority(host, port))
              : Optional.empty();
        });
  }

  /** {@code [address]} with an optional port; the port is null without one. */
  private static Optional<String[]> ipv6(String authority) {
    Matcher ipv6 = IPV6_AUTHORITY.matcher(authority);
    if (!ipv6.matches()) {
      return Optional.empty();
    }
    String suffix = ipv6.group(2);
    if (suffix.isEmpty()) {
      return Optional.of(new String[] {ipv6.group(1), null});
    }
    Matcher port = PORT_SUFFIX.matcher(suffix);
    return port.matches()
        ? Optional.of(new String[] {ipv6.group(1), port.group(1)})
        : Optional.empty();
  }

  /** {@code host} or {@code host:port}; another colon is a wrong form. */
  private static Optional<String[]> hostAndPort(String authority) {
    Matcher matcher = HOST_AND_PORT.matcher(authority);
    if (matcher.matches()) {
      return Optional.of(new String[] {matcher.group(1), matcher.group(2)});
    }
    return authority.indexOf(':') >= 0
        ? Optional.empty()
        : Optional.of(new String[] {authority, null});
  }

  private static boolean validHost(String host, boolean wildcard) {
    return !host.isEmpty()
        && (host.startsWith(IPV6_START)
            || (wildcard ? WILDCARD_HOST : HOST).matcher(host).matches());
  }

  /** The port of the digits, or null outside 1 to 65535; leading zeros count as in the plugin. */
  private static Integer parsePort(String digits) {
    String significant = digits.replaceFirst("^0+(?=\\d)", "");
    if (significant.length() > MAX_PORT_DIGITS) {
      return null;
    }
    int port = Integer.parseInt(significant);
    return port >= 1 && port <= MAX_PORT ? port : null;
  }

  /** Whitespace, control characters, characters outside ASCII and the backslash. */
  private static boolean hasForbiddenCharacter(String value) {
    return value.chars().anyMatch(c -> c <= ' ' || c >= 0x7f || c == '\\');
  }

  private static int indexOfAny(String value, String characters) {
    for (int i = 0; i < value.length(); i++) {
      if (characters.indexOf(value.charAt(i)) >= 0) {
        return i;
      }
    }
    return value.length();
  }
}
