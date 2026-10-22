package de.civitascore.portal.service.validation;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the syntax of a notification allowlist pattern of a named NGSI-LD API (R-49). A pattern
 * names the URLs that client subscriptions through the API may notify, so a too broad pattern opens
 * the platform as a relay to any host.
 *
 * <p>The rules are the rules of the {@code ngsi-ld-guard} plugin for notification targets ({@code
 * rules.lua}), so the portal and the plugin judge the host, port and path of an entry the same way.
 * The scheme is {@code https}, or {@code http} when the entry says so. A {@code *} is a whole host
 * label and matches one or more labels; the last two labels have no {@code *}, so a pattern cannot
 * allow a whole top-level domain. The port is 1 to 65535. No user info, query or fragment, and no
 * {@code ..}, {@code .} segment, {@code %2e}, {@code %2f}, {@code %5c} or {@code \} in the path.
 * The host must not be internal: no {@code localhost}, no host below {@code .localhost}, {@code
 * .local}, {@code .internal}, {@code .localdomain}, {@code .home.arpa}, {@code .svc}, {@code
 * .cluster.local} or the reverse-DNS zones, no single-label name and no IPv4 literal in a loopback,
 * private, link-local, CGNAT, documentation, benchmark or other reserved range. Numeric hosts in
 * other forms (hexadecimal, octal, shortened) and IPv6 literals are not allowed at all, so also no
 * IPv4-mapped or SIIT ({@code ::ffff:0:0:0/96}) address. Only printable ASCII is allowed: no
 * whitespace (also no no-break space) and no other non-ASCII character.
 *
 * <p>The portal is stricter than the plugin on purpose in some cases (IPv6 literals, {@code *} in
 * the last two labels, query and {@code *} in the path, non-ASCII). The shared test vectors in
 * {@code apisix-plugins/ngsi-ld-guard/t/target-cases.json} mark them with {@code portalValid}.
 */
public final class NotificationAllowlistPattern {

  /** Longer patterns are no realistic URL prefix and only cost matching time. */
  public static final int MAX_LENGTH = 2048;

  /** More patterns than this are no allowlist anymore. */
  public static final int MAX_PATTERNS = 100;

  private static final Pattern SHAPE =
      Pattern.compile("^(https?)://([A-Za-z0-9*.-]+)(?::([0-9]{1,5}))?(/[^\\s*?#@]*)?$");

  /** An IPv6 literal as the host. */
  private static final Pattern IPV6_HOST = Pattern.compile("^https?://\\[");

  /** A label that a resolver can read as a number (decimal, octal or hexadecimal). */
  private static final Pattern NUMERIC_LABEL = Pattern.compile("^(0x[0-9a-f]*|[0-9]+)$");

  private static final Pattern DOTTED_QUAD = Pattern.compile("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$");

  /** A path segment {@code .} or {@code ..}, or an encoded dot, slash or backslash. */
  private static final Pattern TRAVERSAL =
      Pattern.compile("\\.\\.|(^|/)\\.(/|$)|%2e|%2f|%5c|\\\\", Pattern.CASE_INSENSITIVE);

  /** Host suffixes that only resolve inside the machine, the local network or the cluster. */
  private static final List<String> INTERNAL_SUFFIXES =
      List.of(
          "localhost",
          "local",
          "internal",
          "localdomain",
          "home.arpa",
          "svc",
          "cluster.local",
          "in-addr.arpa",
          "ip6.arpa");

  private NotificationAllowlistPattern() {}

  /**
   * The problem of a pattern, or empty when the pattern is valid.
   *
   * @param pattern the pattern to check
   * @return a message for the caller, or empty
   */
  public static Optional<String> problemOf(String pattern) {
    if (pattern == null || pattern.isBlank()) {
      return Optional.of("must not be blank");
    }
    if (pattern.length() > MAX_LENGTH) {
      return Optional.of("must be at most " + MAX_LENGTH + " characters");
    }
    if (pattern.chars().anyMatch(c -> c <= ' ' || c > '~')) {
      return Optional.of("must contain only ASCII characters and no whitespace");
    }
    if (IPV6_HOST.matcher(pattern).lookingAt()) {
      return Optional.of("must not name an IPv6 address; use a host name");
    }
    Matcher matcher = SHAPE.matcher(pattern);
    if (!matcher.matches()) {
      return Optional.of(
          "must be an http(s) URL without user info, query or fragment; '*' is allowed in the host"
              + " only");
    }
    String port = matcher.group(3);
    if (port != null && (Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535)) {
      return Optional.of("must have a port from 1 to 65535");
    }
    String path = matcher.group(4);
    if (path != null && TRAVERSAL.matcher(path).find()) {
      return Optional.of(
          "must not contain '..', '.' segments, '%2e', '%2f', '%5c' or '\\' in the path");
    }
    String host = matcher.group(2).toLowerCase(Locale.ROOT);
    List<String> labels = List.of(host.split("\\.", -1));
    if (labels.stream().anyMatch(String::isEmpty)) {
      return Optional.of("must have a valid host");
    }
    if (labels.stream().anyMatch(label -> label.contains("*") && !label.equals("*"))) {
      return Optional.of("may use '*' only as a whole host label, e.g. https://*.example.org/");
    }
    // The internal names first, so that "localhost" gets this message and not the '*' message.
    if (INTERNAL_SUFFIXES.stream()
        .anyMatch(suffix -> host.equals(suffix) || host.endsWith("." + suffix))) {
      return Optional.of("must not name localhost or a local or cluster-internal host");
    }
    if (labels.size() < 2 && !host.contains("*")) {
      return Optional.of(
          "must not name a single-label host; such a name resolves in the local network or the"
              + " cluster");
    }
    if (labels.size() < 2
        || labels.subList(labels.size() - 2, labels.size()).stream()
            .anyMatch(label -> label.contains("*"))) {
      return Optional.of("must name a domain; '*' is not allowed in its last two host labels");
    }
    if (NUMERIC_LABEL.matcher(labels.getLast()).matches() && !isPublicIpv4(host)) {
      return Optional.of("must not name a loopback, private or other internal address");
    }
    return Optional.empty();
  }

  /** True for a dotted-quad IPv4 address outside the internal and reserved ranges. */
  private static boolean isPublicIpv4(String host) {
    if (!DOTTED_QUAD.matcher(host).matches()) {
      return false;
    }
    int[] octets = new int[4];
    String[] parts = host.split("\\.");
    for (int i = 0; i < 4; i++) {
      // A leading zero is read as octal by some resolvers.
      if (parts[i].length() > 1 && parts[i].startsWith("0")) {
        return false;
      }
      octets[i] = Integer.parseInt(parts[i]);
      if (octets[i] > 255) {
        return false;
      }
    }
    int a = octets[0];
    int b = octets[1];
    int c = octets[2];
    boolean internal =
        a == 0 // unspecified, "this network"
            || a == 10 // private
            || a == 127 // loopback
            || (a == 100 && b >= 64 && b <= 127) // CGNAT
            || (a == 169 && b == 254) // link-local
            || (a == 172 && b >= 16 && b <= 31) // private
            || (a == 192 && b == 0 && (c == 0 || c == 2)) // IETF protocol, documentation
            || (a == 192 && b == 88 && c == 99) // 6to4 relay
            || (a == 192 && b == 168) // private
            || (a == 198 && (b == 18 || b == 19)) // benchmark
            || (a == 198 && b == 51 && c == 100) // documentation
            || (a == 203 && b == 0 && c == 113) // documentation
            || a >= 224; // multicast, reserved, broadcast
    return !internal;
  }
}
