package de.civitascore.servicegateway.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** R-3: upper limit for the bodies in memory. */
class BodyBudgetTest {

  @Test
  void reserve_shouldRefuseWhenFullAndAcceptAfterRelease() {
    BodyBudget budget = new BodyBudget(100);

    assertThat(budget.reserve(60)).isTrue();
    assertThat(budget.reserve(50)).isFalse();
    assertThat(budget.reserve(0)).isTrue();
    budget.release(60);
    assertThat(budget.reserve(100)).isTrue();
  }

  @Test
  void create_whenNotPositive_shouldFail() {
    assertThatThrownBy(() -> new BodyBudget(0)).isInstanceOf(GatewayStartException.class);
  }

  @Test
  void reserve_whenValueIsHuge_shouldNotOverflow() {
    BodyBudget budget = new BodyBudget(100);

    assertThat(budget.reserve(60)).isTrue();
    assertThat(budget.reserve(Long.MAX_VALUE)).isFalse();
    assertThat(budget.reserve(40)).isTrue();
  }
}
