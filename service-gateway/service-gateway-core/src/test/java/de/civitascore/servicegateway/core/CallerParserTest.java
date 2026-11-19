package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.servicegateway.api.Caller;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CallerParserTest {

  private final CallerParser parser = new CallerParser(JsonMapper.builder().build());

  private static String encode(String json) {
    return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void parse_whenValidHeader_shouldGiveSubAndClaims() {
    Caller caller = parser.parse(encode("{\"sub\":\"u-1\",\"preferred_username\":\"alice\"}"));

    assertThat(caller.id()).isEqualTo("u-1");
    assertThat(caller.claims()).containsEntry("preferred_username", "alice");
  }

  @Test
  void parse_whenUrlSafeBase64_shouldAccept() {
    String header =
        Base64.getUrlEncoder()
            .encodeToString("{\"sub\":\"u-2\",\"x\":\"??>\"}".getBytes(StandardCharsets.UTF_8));

    assertThat(parser.parse(header).id()).isEqualTo("u-2");
  }

  @Test
  void parse_whenMissingOrMalformed_shouldGiveNull() {
    assertThat(parser.parse(null)).isNull();
    assertThat(parser.parse("")).isNull();
    assertThat(parser.parse("%%%not-base64")).isNull();
    assertThat(parser.parse(encode("not json"))).isNull();
    assertThat(parser.parse(encode("[1,2]"))).isNull();
    assertThat(parser.parse(encode("{\"name\":\"no sub\"}"))).isNull();
    assertThat(parser.parse(encode("{\"sub\":\" \"}"))).isNull();
    assertThat(parser.parse(encode("{\"sub\":42}"))).isNull();
  }

  @Test
  void parse_whenAClaimIsNull_shouldDropTheClaimAndKeepTheCaller() {
    String header =
        java.util.Base64.getEncoder()
            .encodeToString(
                "{\"sub\":\"alice\",\"email\":null}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));

    de.civitascore.servicegateway.api.Caller caller = parser.parse(header);

    assertThat(caller).isNotNull();
    assertThat(caller.id()).isEqualTo("alice");
    assertThat(caller.claims()).doesNotContainKey("email");
  }
}
