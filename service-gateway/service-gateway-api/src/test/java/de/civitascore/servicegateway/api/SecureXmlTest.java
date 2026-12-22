package de.civitascore.servicegateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

class SecureXmlTest {

  private static ByteArrayInputStream xml(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void parse_whenPlainXml_shouldReturnDocument() {
    Document document = SecureXml.parse(xml("<a xmlns=\"urn:x\"><b>1</b></a>"));

    assertThat(document.getDocumentElement().getLocalName()).isEqualTo("a");
  }

  @Test
  void parse_whenExternalEntity_shouldReject() {
    String attack =
        "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>";

    assertThatThrownBy(() -> SecureXml.parse(xml(attack))).isInstanceOf(XmlRejectedException.class);
  }

  @Test
  void parse_whenInternalDtd_shouldReject() {
    String billionLaughs =
        "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY l \"lol\"><!ENTITY l2 \"&l;&l;\">]><a>&l2;</a>";

    assertThatThrownBy(() -> SecureXml.parse(xml(billionLaughs)))
        .isInstanceOf(XmlRejectedException.class);
  }

  @Test
  void parse_whenNotWellFormed_shouldReject() {
    assertThatThrownBy(() -> SecureXml.parse(xml("<a><b></a>")))
        .isInstanceOf(XmlRejectedException.class);
  }
}
