package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.servicegateway.api.AllowedScopes.Scopes;
import de.civitascore.servicegateway.api.ScopesMissingException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-7 and AC-17: the allowed scopes from the headers of APISIX, fail closed. */
class HeaderAllowedScopesTest {

  private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
  private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

  @Test
  void parse_whenScopeIds_shouldGiveTheIdsAndThePools() {
    Scopes scopes =
        HeaderAllowedScopes.parse(values(A + ", " + B), values(B.toString()), false, false);

    assertThat(scopes.all()).isFalse();
    assertThat(scopes.scopeIds()).containsExactlyInAnyOrder(A, B);
    assertThat(scopes.poolIds()).containsExactly(B);
    assertThat(scopes.allows(A, null)).isTrue();
    assertThat(scopes.allows(null, B)).isTrue();
    assertThat(scopes.allows(UUID.randomUUID(), null)).isFalse();
  }

  @Test
  void parse_whenWildcard_shouldAllowEverythingAndIgnoreThePools() {
    Scopes scopes = HeaderAllowedScopes.parse(values("*"), values(A.toString()), false, false);

    assertThat(scopes.all()).isTrue();
    assertThat(scopes.poolIds()).isEmpty();
    assertThat(scopes.allows(UUID.randomUUID(), null)).isTrue();
  }

  @Test
  void parse_whenEmptyHeader_shouldGiveNoScopes() {
    Scopes scopes = HeaderAllowedScopes.parse(values(""), values(), false, false);

    assertThat(scopes).isEqualTo(new Scopes(false, Set.of(), Set.of()));
    assertThat(scopes.allows(A, A)).isFalse();
  }

  @Test
  void parse_whenScopeHeaderMissingOnAuthenticatedRoute_shouldRefuse() {
    assertThatThrownBy(
            () -> HeaderAllowedScopes.parse(values(), values(A.toString()), false, false))
        .isInstanceOf(ScopesMissingException.class)
        .hasMessageContaining("missing");
  }

  @Test
  void parse_whenAnonymousWithoutScopeHeader_shouldGiveNoScopes() {
    Scopes scopes = HeaderAllowedScopes.parse(values(), values(), true, true);

    assertThat(scopes).isEqualTo(new Scopes(false, Set.of(), Set.of()));
  }

  @Test
  void parse_whenAnonymousWithInvalidOrPoolOnlyHeader_shouldRefuse() {
    assertThatThrownBy(() -> HeaderAllowedScopes.parse(values("x"), values(), true, true))
        .isInstanceOf(ScopesMissingException.class);
    assertThatThrownBy(() -> HeaderAllowedScopes.parse(values(), values(A.toString()), true, true))
        .isInstanceOf(ScopesMissingException.class);
  }

  @Test
  void parse_whenValueInvalid_shouldRefuseWithoutTheValue() {
    for (List<String> scope :
        List.of(
            List.of("not-a-uuid"),
            List.of("1-1-1-1-1"),
            List.of(A + ",,"),
            List.of("*," + A),
            List.of(A.toString(), B.toString()))) {
      assertThatThrownBy(() -> HeaderAllowedScopes.parse(values(scope), values(), false, false))
          .isInstanceOf(ScopesMissingException.class)
          .message()
          .doesNotContain("not-a-uuid");
    }
    assertThatThrownBy(
            () -> HeaderAllowedScopes.parse(values(A.toString()), values("x"), false, false))
        .isInstanceOf(ScopesMissingException.class);
  }

  // #2806: APISIX does not forward an empty header that OPA returns
  @Test
  void parse_whenCallerOnOptionalRouteWithoutScopeHeader_shouldGiveNoScopesAndThePools() {
    assertThat(HeaderAllowedScopes.parse(values(), values(), false, true))
        .isEqualTo(new Scopes(false, Set.of(), Set.of()));
    assertThat(HeaderAllowedScopes.parse(values(), values(A.toString()), false, true))
        .isEqualTo(new Scopes(false, Set.of(), Set.of(A)));
  }

  @Test
  void parse_whenCallerOnOptionalRouteWithInvalidHeader_shouldRefuse() {
    assertThatThrownBy(() -> HeaderAllowedScopes.parse(values("x"), values(), false, true))
        .isInstanceOf(ScopesMissingException.class);
    assertThatThrownBy(() -> HeaderAllowedScopes.parse(values(), values("x"), false, true))
        .isInstanceOf(ScopesMissingException.class);
    assertThatThrownBy(
            () ->
                HeaderAllowedScopes.parse(
                    values(A.toString(), B.toString()), values(), false, true))
        .isInstanceOf(ScopesMissingException.class);
  }

  private static Enumeration<String> values(String... values) {
    return Collections.enumeration(List.of(values));
  }

  private static Enumeration<String> values(List<String> values) {
    return Collections.enumeration(values);
  }
}
