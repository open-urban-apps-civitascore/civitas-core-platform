package de.civitascore.portal.service.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("NotificationAllowlistPattern")
class NotificationAllowlistPatternTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://*.stadt-x.de/",
        "https://partner.example.org/hook",
        "https://partner.example.org",
        "https://*.partner.example.org:8443/notify/v1",
        "https://api.*.partner.example.org/",
        "https://partner.example.org:1/",
        "https://partner.example.org:65535/",
        "https://partner.example.org/a.b/c.json",
        "http://partner.example.org/hook",
        "https://8.8.8.8/hook",
        "https://192.0.3.1/",
        "https://198.20.0.1/",
        "https://example.org.de/"
      })
  @DisplayName("accepts a pattern inside the rules")
  void acceptsValidPattern(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        " ",
        "partner.example.org",
        "ftp://partner.example.org/",
        "https://*/",
        "https://*.de/",
        "https://example.*/",
        "https://*",
        "https://example/",
        "https://partner.example.org/*",
        "https://partner.example.org/hook?token=1",
        "https://partner.example.org/hook#part",
        "https://user:secret@partner.example.org/",
        "https://partner..example.org/",
        "https://partner.example.org /hook",
        "https://*allowed.example.com/",
        "https://api-*.partner.example.org/",
        "https://partner.example.org:0/",
        "https://partner.example.org:99999/",
        "https://partner.example.org:65536/",
        "https://partner.example.org/../admin",
        "https://partner.example.org/a/..",
        "https://partner.example.org/./a",
        "https://partner.example.org/%2e%2e/admin",
        "https://partner.example.org/%2E/admin",
        "https://partner.example.org/a%2fb",
        "https://partner.example.org/a\\b",
        "https://partner.example.org/a%5cb"
      })
  @DisplayName("rejects a pattern outside the rules")
  void rejectsInvalidPattern(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern)).isPresent();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://localhost:3000/hook",
        "https://localhost/",
        "http://*.localhost/",
        "https://app.localhost/",
        "http://portal-backend.civitas.svc/",
        "https://*.civitas.svc.cluster.local/",
        "https://intranet/",
        "http://127.0.0.1:8080/",
        "https://10.0.0.5/",
        "https://172.16.4.1/",
        "https://192.168.1.10/",
        "https://169.254.169.254/latest",
        "https://100.64.0.1/",
        "https://0.0.0.0/",
        "https://10.*.0.1/",
        "https://0x7f.1/",
        "https://127.1/",
        "https://010.0.0.1/",
        "https://2130706433.0/",
        "https://[::1]/",
        "https://[2001:db8::1]/",
        "https://printer.local/",
        "https://*.local/",
        "https://db.internal/",
        "https://*.corp.internal/",
        "https://nas.localdomain/",
        "https://router.home.arpa/",
        "https://*.home.arpa/",
        "https://1.0.0.127.in-addr.arpa/",
        "https://192.0.0.1/",
        "https://192.0.2.10/",
        "https://192.88.99.1/",
        "https://198.18.0.1/",
        "https://198.19.255.1/",
        "https://198.51.100.7/",
        "https://203.0.113.9/",
        "https://240.0.0.1/",
        "https://255.255.255.255/"
      })
  @DisplayName("rejects a loopback, private or cluster-internal host")
  void rejectsInternalHost(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern)).isPresent();
  }

  /**
   * The test vectors the plugin and the frontend share (G-14). {@code portalValid} marks a case
   * where the portal is stricter than the plugin on purpose; otherwise {@code valid} applies.
   */
  static Stream<Arguments> sharedEntryCases() {
    JsonNode root =
        new JsonMapper()
            .readTree(Path.of("../apisix-plugins/ngsi-ld-guard/t/target-cases.json").toFile());
    return StreamSupport.stream(root.get("entries").spliterator(), false)
        .map(
            c ->
                Arguments.of(
                    c.get("entry").asString(),
                    c.has("portalValid")
                        ? c.get("portalValid").asBoolean()
                        : c.get("valid").asBoolean()));
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @MethodSource("sharedEntryCases")
  @DisplayName("judges the shared plugin test vectors like the plugin, or stricter where marked")
  void judgesSharedEntryCases(String entry, boolean valid) {
    assertThat(NotificationAllowlistPattern.problemOf(entry).isEmpty()).isEqualTo(valid);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://partner.example.org/a\u00a0b",
        "https://partner.example.org/\u00fc",
        "https://partner.example.org/a\tb",
        "https://partner.example.org/a\u2003b"
      })
  @DisplayName("rejects non-ASCII characters and whitespace with a specific message (G-10)")
  void rejectsNonAsciiAndWhitespace(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern))
        .hasValue("must contain only ASCII characters and no whitespace");
  }

  @ParameterizedTest
  @ValueSource(strings = {"http://localhost:8080/", "https://LOCALHOST/", "http://*.localhost/"})
  @DisplayName("names localhost in the message, not the '*' rule (G-10)")
  void namesLocalhost(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern))
        .hasValueSatisfying(
            message -> assertThat(message).contains("localhost").doesNotContain("'*'"));
  }

  @Test
  @DisplayName("names a single-label host and an internal address in the message (G-10)")
  void namesSingleLabelAndInternalAddress() {
    assertThat(NotificationAllowlistPattern.problemOf("https://intranet/"))
        .hasValueSatisfying(message -> assertThat(message).contains("single-label"));
    assertThat(NotificationAllowlistPattern.problemOf("https://10.0.0.5/"))
        .hasValueSatisfying(message -> assertThat(message).contains("private"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://[::ffff:0:7f00:1]/",
        "https://[::ffff:0:127.0.0.1]/",
        "https://[::ffff:127.0.0.1]/",
        "https://[2001:4860:4860::8888]/"
      })
  @DisplayName("rejects every IPv6 literal, also IPv4-mapped and SIIT addresses (G-9)")
  void rejectsIpv6Literal(String pattern) {
    assertThat(NotificationAllowlistPattern.problemOf(pattern))
        .hasValueSatisfying(message -> assertThat(message).contains("IPv6"));
  }

  @Test
  @DisplayName("rejects null and an overlong pattern")
  void rejectsNullAndOverlongPattern() {
    assertThat(NotificationAllowlistPattern.problemOf(null)).isPresent();
    assertThat(
            NotificationAllowlistPattern.problemOf(
                "https://example.org/" + "a".repeat(NotificationAllowlistPattern.MAX_LENGTH)))
        .isPresent();
  }
}
