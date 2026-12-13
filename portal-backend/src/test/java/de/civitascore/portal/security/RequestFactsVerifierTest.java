package de.civitascore.portal.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.ObjectMapper;

class RequestFactsVerifierTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final UUID POOL_A = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
  private static final UUID POOL_B = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");

  private static String encode(Object document) {
    byte[] json = MAPPER.writeValueAsString(document).getBytes(StandardCharsets.UTF_8);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
  }

  private static String ok(Map<String, ?> facts) {
    return encode(Map.of("v", 1, "status", "ok", "facts", facts));
  }

  private static Map<String, Object> facts(String pointer, Object value) {
    HashMap<String, Object> facts = new HashMap<>();
    facts.put(pointer, value);
    return facts;
  }

  private static RequestFactsVerifier verifierWith(String header) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    if (header != null) {
      request.addHeader(RequestFactsVerifier.HEADER_NAME, header);
    }
    return new RequestFactsVerifier(request, MAPPER);
  }

  @Nested
  @DisplayName("requireUuid")
  class RequireUuid {

    @Test
    @DisplayName("accepts the value the facts carry")
    void matchingValue() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", POOL_A.toString())));

      assertThatCode(() -> verifier.requireUuid("/datapoolId", POOL_A)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("compares UUIDs regardless of letter case")
    void caseInsensitive() {
      RequestFactsVerifier verifier =
          verifierWith(ok(facts("/datapoolId", POOL_A.toString().toUpperCase())));

      assertThatCode(() -> verifier.requireUuid("/datapoolId", POOL_A)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("treats an absent field like null")
    void absentIsNull() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatCode(() -> verifier.requireUuid("/datapoolId", null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("accepts an explicit null for null")
    void explicitNull() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", null)));

      assertThatCode(() -> verifier.requireUuid("/datapoolId", null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a different value")
    void mismatch() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", POOL_A.toString())));

      assertThatThrownBy(() -> verifier.requireUuid("/datapoolId", POOL_B))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("rejects a value when the facts carry none")
    void valueButAbsentFact() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatThrownBy(() -> verifier.requireUuid("/datapoolId", POOL_A))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("rejects null when the facts carry a value")
    void nullButFactValue() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", POOL_A.toString())));

      assertThatThrownBy(() -> verifier.requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("rejects a fact that is not a UUID")
    void notAUuid() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", "pool-a")));

      assertThatThrownBy(() -> verifier.requireUuid("/datapoolId", POOL_A))
          .isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  @DisplayName("requirePresentUuid")
  class RequirePresentUuid {

    @Test
    @DisplayName("accepts a present null")
    void presentNull() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", null)));

      assertThatCode(() -> verifier.requirePresentUuid("/datapoolId", null))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects an absent field")
    void absent() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatThrownBy(() -> verifier.requirePresentUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  @DisplayName("requireUuidOrUnchanged")
  class RequireUuidOrUnchanged {

    @Test
    @DisplayName("accepts the id the facts carry")
    void matchingFact() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/id", POOL_B.toString())));

      assertThatCode(() -> verifier.requireUuidOrUnchanged("/id", POOL_B, POOL_A))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("accepts the stored id when the body lacked the field")
    void absentKeepsStored() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatCode(() -> verifier.requireUuidOrUnchanged("/id", POOL_A, POOL_A))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a new id when the body lacked the field")
    void absentButChanged() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatThrownBy(() -> verifier.requireUuidOrUnchanged("/id", POOL_B, POOL_A))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("rejects an id the facts do not carry")
    void differentFact() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/id", POOL_A.toString())));

      assertThatThrownBy(() -> verifier.requireUuidOrUnchanged("/id", POOL_B, POOL_A))
          .isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  @DisplayName("requireUuidsOrUnchanged")
  class RequireUuidsOrUnchanged {

    @Test
    @DisplayName("accepts the listed ids in any order")
    void sameSet() {
      RequestFactsVerifier verifier =
          verifierWith(
              ok(facts("/ids", List.of(POOL_B.toString(), POOL_A.toString(), POOL_A.toString()))));

      assertThatCode(
              () -> verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A, POOL_B), Set.of()))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects an id the facts do not list")
    void extraId() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/ids", List.of(POOL_A.toString()))));

      assertThatThrownBy(() ->
              verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A, POOL_B), Set.of(POOL_B)))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("accepts the stored ids when the body lacked the field")
    void absentKeepsStored() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatCode(
              () -> verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A), Set.of(POOL_A)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects new ids when the body lacked the field")
    void absentButChanged() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatThrownBy(() ->
              verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A, POOL_B), Set.of(POOL_A)))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("treats a null list like an absent field")
    void nullKeepsStored() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/ids", null)));

      assertThatCode(
              () -> verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A), Set.of(POOL_A)))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a fact that is not a list")
    void notAList() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/ids", POOL_A.toString())));

      assertThatThrownBy(
              () -> verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A), Set.of(POOL_A)))
          .isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  @DisplayName("withVouchedIds")
  class WithVouchedIds {

    @Test
    @DisplayName("accepts vouched ids without facts inside the action")
    void vouchedInside() {
      RequestFactsVerifier verifier = verifierWith(null);

      assertThatCode(() ->
              verifier.withVouchedIds(
                  Set.of(POOL_A, POOL_B),
                  () -> {
                    verifier.requireUuidOrUnchanged("/id", POOL_A, null);
                    verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A, POOL_B), Set.of());
                    return null;
                  }))
          .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("reads the facts when one id is not vouched for")
    void notAllVouched() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));

      assertThatThrownBy(() ->
              verifier.withVouchedIds(
                  Set.of(POOL_A),
                  () -> {
                    verifier.requireUuidsOrUnchanged("/ids", List.of(POOL_A, POOL_B), Set.of());
                    return null;
                  }))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("vouches for nothing after the action")
    void notAfter() {
      RequestFactsVerifier verifier = verifierWith(ok(Map.of()));
      verifier.withVouchedIds(Set.of(POOL_A), () -> null);

      assertThatThrownBy(() -> verifier.requireUuidOrUnchanged("/id", POOL_A, null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("does not vouch for null")
    void notNull() {
      RequestFactsVerifier verifier = verifierWith(ok(facts("/datapoolId", POOL_A.toString())));

      assertThatThrownBy(() ->
              verifier.withVouchedIds(
                  Set.of(POOL_B),
                  () -> {
                    verifier.requireUuid("/datapoolId", null);
                    return null;
                  }))
          .isInstanceOf(AccessDeniedException.class);
    }
  }

  @Nested
  @DisplayName("an unusable header")
  class UnusableHeader {

    @Test
    @DisplayName("is rejected when missing")
    void missing() {
      assertThatThrownBy(() -> verifierWith(null).requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("is rejected when not base64url")
    void notBase64() {
      assertThatThrownBy(() -> verifierWith("%%%").requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("is rejected when not JSON")
    void notJson() {
      String header =
          Base64.getUrlEncoder()
              .withoutPadding()
              .encodeToString("hello".getBytes(StandardCharsets.UTF_8));

      assertThatThrownBy(() -> verifierWith(header).requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("is rejected when the status is not ok")
    void statusNotOk() {
      String header = encode(Map.of("v", 1, "status", "too_large", "facts", Map.of()));

      assertThatThrownBy(() -> verifierWith(header).requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("is rejected with an unknown version")
    void unknownVersion() {
      String header = encode(Map.of("v", 2, "status", "ok", "facts", Map.of()));

      assertThatThrownBy(() -> verifierWith(header).requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("is rejected when facts is not an object")
    void factsNotObject() {
      String header = encode(Map.of("v", 1, "status", "ok", "facts", List.of()));

      assertThatThrownBy(() -> verifierWith(header).requireUuid("/datapoolId", null))
          .isInstanceOf(AccessDeniedException.class);
    }
  }
}
