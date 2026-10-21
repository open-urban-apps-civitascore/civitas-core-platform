package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.civitascore.portal.service.NgsiLdContextService;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
@DisplayName("NgsiLdContextController")
class NgsiLdContextControllerTest {

  private static final String ID =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0:WeatherObserved";

  @Mock private NgsiLdContextService ngsiLdContextService;

  @InjectMocks private NgsiLdContextController controller;

  @Test
  @DisplayName("serves the context as cacheable JSON-LD")
  void servesCacheableJsonLd() {
    Map<String, Object> context = Map.of("@context", "x");
    when(ngsiLdContextService.context(ID)).thenReturn(Optional.of(context));

    ResponseEntity<Map<String, Object>> response = controller.context(ID);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(NgsiLdContextController.JSON_LD);
    assertThat(response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL))
        .isEqualTo("max-age=86400, private");
    assertThat(response.getBody()).isSameAs(context);
  }

  @Test
  @DisplayName("answers 404 when the ID names no AVAILABLE version")
  void answersNotFound() {
    when(ngsiLdContextService.context(ID)).thenReturn(Optional.empty());

    assertThat(controller.context(ID).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }
}
