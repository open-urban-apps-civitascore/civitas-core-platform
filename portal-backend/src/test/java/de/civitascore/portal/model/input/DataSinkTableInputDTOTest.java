package de.civitascore.portal.model.input;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("DataSinkTableInputDTO Validation Tests")
class DataSinkTableInputDTOTest {

  private static final Validator VALIDATOR =
      Validation.buildDefaultValidatorFactory().getValidator();

  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";

  private DataSinkTableInputDTO valid() {
    DataSinkTableInputDTO dto = new DataSinkTableInputDTO();
    dto.setName("traffic_counts");
    dto.setElement(ELEMENT);
    return dto;
  }

  private static String singleViolationPath(DataSinkTableInputDTO dto) {
    Set<ConstraintViolation<DataSinkTableInputDTO>> violations = VALIDATOR.validate(dto);
    assertThat(violations).hasSize(1);
    return violations.iterator().next().getPropertyPath().toString();
  }

  @Test
  @DisplayName("Fully populated DTO should have no violations")
  void fullyPopulatedDtoShouldPass() {
    assertThat(VALIDATOR.validate(valid())).isEmpty();
  }

  @Test
  @DisplayName("Missing element should fail validation")
  void missingElementShouldFail() {
    DataSinkTableInputDTO dto = valid();
    dto.setElement(null);

    assertThat(singleViolationPath(dto)).isEqualTo("element");
  }

  @Test
  @DisplayName("Missing name should fail validation")
  void missingNameShouldFail() {
    DataSinkTableInputDTO dto = valid();
    dto.setName(null);

    assertThat(singleViolationPath(dto)).isEqualTo("name");
  }

  @ParameterizedTest
  @ValueSource(strings = {"a", "_staging", "Traffic_2024", "t1"})
  @DisplayName("name that is a plain identifier should pass")
  void plainIdentifierShouldPass(String name) {
    DataSinkTableInputDTO dto = valid();
    dto.setName(name);

    assertThat(VALIDATOR.validate(dto)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"1table", "traffic-counts", "traffic counts", "straße", "a.b"})
  @DisplayName("name that is not a plain identifier should fail validation")
  void nonIdentifierShouldFail(String name) {
    DataSinkTableInputDTO dto = valid();
    dto.setName(name);

    assertThat(singleViolationPath(dto)).isEqualTo("name");
  }

  @Test
  @DisplayName("name at the PostgreSQL identifier limit should pass, one longer should fail")
  void nameLengthLimit() {
    DataSinkTableInputDTO atLimit = valid();
    atLimit.setName("t".repeat(63));
    DataSinkTableInputDTO tooLong = valid();
    tooLong.setName("t".repeat(64));

    assertThat(VALIDATOR.validate(atLimit)).isEmpty();
    assertThat(singleViolationPath(tooLong)).isEqualTo("name");
  }
}
