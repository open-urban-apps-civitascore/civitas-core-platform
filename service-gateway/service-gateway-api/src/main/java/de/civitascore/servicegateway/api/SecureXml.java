package de.civitascore.servicegateway.api;

import java.io.IOException;
import java.io.InputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

/**
 * Hardened XML parser for modules that read XML (TR-03187 W-12): no DTD, no external entities, no
 * XInclude. A document with a DTD is rejected.
 */
public final class SecureXml {

  private SecureXml() {}

  /**
   * Makes a hardened, namespace-aware factory.
   *
   * @return a factory that rejects a DTD and external entities
   */
  public static DocumentBuilderFactory documentBuilderFactory() {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    try {
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException("The XML parser cannot be hardened", e);
    }
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    factory.setNamespaceAware(true);
    return factory;
  }

  /**
   * Parses XML with the hardened factory.
   *
   * @param input the XML
   * @return the document
   * @throws XmlRejectedException when the XML is not well-formed or has a DTD; the core answers 400
   */
  public static Document parse(InputStream input) {
    try {
      DocumentBuilder builder = documentBuilderFactory().newDocumentBuilder();
      builder.setErrorHandler(null);
      return builder.parse(input);
    } catch (SAXException | IOException e) {
      throw new XmlRejectedException("XML rejected", e);
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException("The XML parser cannot be created", e);
    }
  }
}
