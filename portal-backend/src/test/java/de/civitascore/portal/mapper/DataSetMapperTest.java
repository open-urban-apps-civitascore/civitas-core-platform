package de.civitascore.portal.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DataSetMapper Tests")
class DataSetMapperTest {

  private final DataSetMapper mapper = new DataSetMapperImpl();

  @Test
  @DisplayName("DataSetInputDTO.namedApis default must be null (load-bearing PATCH contract)")
  void namedApisDefaultMustBeNull() {
    // The PATCH reconciler in DataSetService.postConvertToEntity treats null as "field omitted,
    // leave entity untouched" and empty list as "clear collection". Defaulting to an empty list
    // would silently wipe saga-populated routeIds on every PATCH that omits namedApis.
    assertThat(new DataSetInputDTO().getNamedApis()).isNull();
  }

  @Test
  @DisplayName("updateEntity does not wipe namedApis when input has no namedApis field")
  void updateEntityPreservesNamedApis() {
    DataSet entity = new DataSet();
    entity.setName("dataset");

    NamedApi traffic = new NamedApi();
    traffic.setName("Traffic");
    traffic.setSlug("traffic");
    traffic.setStandard(ApiStandard.STA);
    NamedApi weather = new NamedApi();
    weather.setName("Weather");
    weather.setSlug("weather");
    weather.setStandard(ApiStandard.OWS);
    entity.setNamedApis(Set.of(traffic, weather));

    DataSetInputDTO input = new DataSetInputDTO();
    input.setName("dataset-renamed");

    mapper.updateEntity(entity, input);

    assertThat(entity.getNamedApis())
        .extracting(NamedApi::getSlug)
        .containsExactlyInAnyOrder("traffic", "weather");
    assertThat(entity.getName()).isEqualTo("dataset-renamed");
  }

  @Test
  @DisplayName("subscriptionsEnabled is false when the input does not send it (AC-55)")
  void subscriptionsEnabledDefaultsToFalse() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);

    assertThat(dto.getSubscriptionsEnabled()).isFalse();
    assertThat(mapper.toNamedApiEntity(dto).isSubscriptionsEnabled()).isFalse();
    assertThat(new NamedApi().isSubscriptionsEnabled()).isFalse();
  }

  @Test
  @DisplayName("subscriptionsEnabled goes from the input to the entity and to the output")
  void subscriptionsEnabledIsMapped() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);
    dto.setSubscriptionsEnabled(true);

    NamedApi entity = mapper.toNamedApiEntity(dto);

    assertThat(entity.isSubscriptionsEnabled()).isTrue();
    assertThat(mapper.toNamedApiOutputDto(entity).isSubscriptionsEnabled()).isTrue();
  }

  @Test
  @DisplayName("writesEnabled is false when the input does not send it (AC-50)")
  void writesEnabledDefaultsToFalse() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);

    assertThat(dto.getWritesEnabled()).isFalse();
    assertThat(mapper.toNamedApiEntity(dto).isWritesEnabled()).isFalse();
    assertThat(new NamedApi().isWritesEnabled()).isFalse();
  }

  @Test
  @DisplayName("writesEnabled goes from the input to the entity and to the output (AC-51)")
  void writesEnabledIsMapped() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);
    dto.setWritesEnabled(true);

    NamedApi entity = mapper.toNamedApiEntity(dto);

    assertThat(entity.isWritesEnabled()).isTrue();
    assertThat(mapper.toNamedApiOutputDto(entity).isWritesEnabled()).isTrue();
    assertThat(entity.isSubscriptionsEnabled()).isFalse();
  }

  @Test
  @DisplayName("notificationAllowlist is empty when the input does not send it (R-49)")
  void notificationAllowlistDefaultsToEmpty() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);

    assertThat(dto.getNotificationAllowlist()).isEmpty();
    assertThat(mapper.toNamedApiEntity(dto).getNotificationAllowlist()).isEmpty();
    assertThat(new NamedApi().getNotificationAllowlist()).isEmpty();
    assertThat(NamedApi.builder().build().getNotificationAllowlist()).isEmpty();
    assertThat(mapper.toNamedApiOutputDto(new NamedApi()).getNotificationAllowlist()).isEmpty();
  }

  @Test
  @DisplayName("notificationAllowlist goes from the input to the entity and to the output (R-49)")
  void notificationAllowlistIsMapped() {
    NamedApiInputDTO dto = new NamedApiInputDTO();
    dto.setSlug("ngsi-ld");
    dto.setStandard(ApiStandard.NGSI_LD);
    dto.setNotificationAllowlist(List.of("https://*.stadt-x.de/"));

    NamedApi entity = mapper.toNamedApiEntity(dto);

    assertThat(entity.getNotificationAllowlist()).containsExactly("https://*.stadt-x.de/");
    assertThat(mapper.toNamedApiOutputDto(entity).getNotificationAllowlist())
        .containsExactly("https://*.stadt-x.de/");
  }

  // The portal lists the APIs a removal takes along by matching Layers to them through this id.
  @Test
  @DisplayName("toNamedApiOutputDto carries the id that Layers reference")
  void namedApiOutputCarriesItsId() {
    NamedApi api = new NamedApi();
    api.setId(UUID.randomUUID());
    api.setSlug("map");
    api.setStandard(ApiStandard.OWS);

    assertThat(mapper.toNamedApiOutputDto(api).getId()).isEqualTo(api.getId());
  }
}
