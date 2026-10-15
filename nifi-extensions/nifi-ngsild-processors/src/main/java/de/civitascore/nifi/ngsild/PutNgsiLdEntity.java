/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.apache.nifi.annotation.behavior.InputRequirement;
import org.apache.nifi.annotation.behavior.InputRequirement.Requirement;
import org.apache.nifi.annotation.behavior.WritesAttribute;
import org.apache.nifi.annotation.behavior.WritesAttributes;
import org.apache.nifi.annotation.documentation.CapabilityDescription;
import org.apache.nifi.annotation.documentation.Tags;
import org.apache.nifi.components.PropertyDescriptor;
import org.apache.nifi.components.ValidationContext;
import org.apache.nifi.components.ValidationResult;
import org.apache.nifi.flowfile.FlowFile;
import org.apache.nifi.processor.AbstractProcessor;
import org.apache.nifi.processor.ProcessContext;
import org.apache.nifi.processor.ProcessSession;
import org.apache.nifi.processor.Relationship;
import org.apache.nifi.processor.util.StandardValidators;
import org.apache.nifi.web.client.provider.api.WebClientServiceProvider;

/**
 * Writes flat JSON records as NGSI-LD entities into a broker with one batch upsert per invocation.
 *
 * <p>One FlowFile is one record and one entity. The upsert uses {@code options=update}, so the
 * attributes of a record replace those of the stored entity and the other attributes stay.
 */
@Tags({"NGSI-LD", "broker", "upsert", "civitas"})
@CapabilityDescription(
    "Writes JSON records as NGSI-LD entities into a broker with"
        + " POST /ngsi-ld/v1/entityOperations/upsert?options=update. One record becomes one entity.")
@InputRequirement(Requirement.INPUT_REQUIRED)
@WritesAttributes({
  @WritesAttribute(
      attribute = PutNgsiLdEntity.ERROR_MESSAGE,
      description = "Why the record went to failure or retry."),
  @WritesAttribute(
      attribute = PutNgsiLdEntity.RETRY_COUNT,
      description = "How many times the record went to retry.")
})
public class PutNgsiLdEntity extends AbstractProcessor {

  public static final String ERROR_MESSAGE = "ngsild.error.message";
  public static final String RETRY_COUNT = "ngsild.retry.count";

  private static final int MAXIMUM_RECORDS_PER_REQUEST = 1000;
  private static final int MULTI_STATUS = 207;

  static final PropertyDescriptor BROKER_URL =
      new PropertyDescriptor.Builder()
          .name("Broker URL")
          .displayName("Broker URL")
          .description("The base URL of the NGSI-LD broker, without /ngsi-ld/v1.")
          .required(true)
          .addValidator(StandardValidators.URL_VALIDATOR)
          .build();

  static final PropertyDescriptor DATASET_ID =
      new PropertyDescriptor.Builder()
          .name("Dataset ID")
          .displayName("Dataset ID")
          .description(
              "The id of the Dataset the entities belong to, a UUID in lower case. Entity ids and"
                  + " Relationship objects start with urn:ngsi-ld:<Dataset ID>:.")
          .required(true)
          .addValidator(
              StandardValidators.createRegexMatchingValidator(
                  Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
          .build();

  static final PropertyDescriptor ENTITY_TYPE =
      new PropertyDescriptor.Builder()
          .name("Entity Type")
          .displayName("Entity Type")
          .description("The NGSI-LD type of every entity.")
          .required(true)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor ENTITY_ID_FIELD =
      new PropertyDescriptor.Builder()
          .name("Entity Id Field")
          .displayName("Entity Id Field")
          .description("The record field that holds the entity id.")
          .required(true)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor CONTEXT_URL =
      new PropertyDescriptor.Builder()
          .name("Context URL")
          .displayName("Context URL")
          .description("The JSON-LD @context every entity names.")
          .required(true)
          .addValidator(StandardValidators.URL_VALIDATOR)
          .build();

  static final PropertyDescriptor ATTRIBUTE_TYPES =
      new PropertyDescriptor.Builder()
          .name("Attribute Types")
          .displayName("Attribute Types")
          .description(
              "A JSON object from attribute name to Property, Relationship, GeoProperty or"
                  + " LanguageProperty. Only these attributes are allowed in a record.")
          .required(true)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor VALUE_SCHEMAS =
      new PropertyDescriptor.Builder()
          .name("Value Schemas")
          .displayName("Value Schemas")
          .description(
              "A JSON object from attribute name to the JSON Schema of its value (draft-07 keywords"
                  + " type, enum, minimum, maximum, minLength, maxLength, pattern, format, items,"
                  + " properties, required, additionalProperties). A record with a value that does"
                  + " not match goes to failure.")
          .required(false)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor REQUIRED_ATTRIBUTES =
      new PropertyDescriptor.Builder()
          .name("Required Attributes")
          .displayName("Required Attributes")
          .description(
              "A JSON array of attribute names. A record without a value for one of them goes to"
                  + " failure.")
          .required(false)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor PATTERN_TIMEOUT =
      new PropertyDescriptor.Builder()
          .name("Pattern Timeout")
          .displayName("Pattern Timeout")
          .description(
              "The longest time the pattern checks of the Value Schemas may take for one record."
                  + " A record whose checks take longer goes to failure.")
          .required(true)
          .defaultValue("100 ms")
          .addValidator(
              StandardValidators.createTimePeriodValidator(
                  1, TimeUnit.MILLISECONDS, 60, TimeUnit.SECONDS))
          .build();

  static final PropertyDescriptor OBSERVED_AT_FIELD =
      new PropertyDescriptor.Builder()
          .name("Observed At Field")
          .displayName("Observed At Field")
          .description(
              "A record field whose value becomes observedAt of every attribute. The field itself"
                  + " is not sent.")
          .required(false)
          .addValidator(StandardValidators.NON_BLANK_VALIDATOR)
          .build();

  static final PropertyDescriptor WEB_CLIENT_SERVICE =
      new PropertyDescriptor.Builder()
          .name("Web Client Service Provider")
          .displayName("Web Client Service Provider")
          .description("The HTTP client. Its properties carry TLS, proxy and timeouts.")
          .required(true)
          .identifiesControllerService(WebClientServiceProvider.class)
          .build();

  static final PropertyDescriptor RECORDS_PER_REQUEST =
      new PropertyDescriptor.Builder()
          .name("Records per Request")
          .displayName("Records per Request")
          .description("How many records one upsert request may carry.")
          .required(true)
          .defaultValue("50")
          .addValidator(
              StandardValidators.createLongValidator(1, MAXIMUM_RECORDS_PER_REQUEST, true))
          .build();

  static final PropertyDescriptor MAX_RETRIES =
      new PropertyDescriptor.Builder()
          .name("Max Retries")
          .displayName("Max Retries")
          .description(
              "How many times a record may go to retry. When the next attempt would go to retry"
                  + " again, the record goes to failure.")
          .required(true)
          .defaultValue("5")
          .addValidator(StandardValidators.NON_NEGATIVE_INTEGER_VALIDATOR)
          .build();

  static final Relationship SUCCESS =
      new Relationship.Builder()
          .name("success")
          .description("The broker stored the entity.")
          .build();

  static final Relationship FAILURE =
      new Relationship.Builder()
          .name("failure")
          .description("The record or the entity was rejected. The same data fails again.")
          .build();

  static final Relationship RETRY =
      new Relationship.Builder()
          .name("retry")
          .description("The request did not complete or the broker answered with a server error.")
          .build();

  private static final List<PropertyDescriptor> PROPERTIES =
      List.of(
          BROKER_URL,
          DATASET_ID,
          ENTITY_TYPE,
          ENTITY_ID_FIELD,
          CONTEXT_URL,
          ATTRIBUTE_TYPES,
          VALUE_SCHEMAS,
          REQUIRED_ATTRIBUTES,
          PATTERN_TIMEOUT,
          OBSERVED_AT_FIELD,
          WEB_CLIENT_SERVICE,
          RECORDS_PER_REQUEST,
          MAX_RETRIES);

  private static final Set<Relationship> RELATIONSHIPS = Set.of(SUCCESS, FAILURE, RETRY);

  private final ObjectMapper mapper = new ObjectMapper();

  @Override
  protected List<PropertyDescriptor> getSupportedPropertyDescriptors() {
    return PROPERTIES;
  }

  @Override
  public Set<Relationship> getRelationships() {
    return RELATIONSHIPS;
  }

  @Override
  protected Collection<ValidationResult> customValidate(ValidationContext context) {
    List<ValidationResult> results = new ArrayList<>();
    String types = context.getProperty(ATTRIBUTE_TYPES).getValue();
    if (types != null) {
      try {
        AttributeType.parse(mapper, types);
      } catch (IllegalArgumentException e) {
        results.add(
            new ValidationResult.Builder()
                .subject(ATTRIBUTE_TYPES.getDisplayName())
                .input(types)
                .valid(false)
                .explanation(e.getMessage())
                .build());
      }
    }
    try {
      ValueSchemas.parse(
          mapper,
          context.getProperty(VALUE_SCHEMAS).getValue(),
          context.getProperty(REQUIRED_ATTRIBUTES).getValue());
    } catch (IllegalArgumentException e) {
      results.add(
          new ValidationResult.Builder()
              .subject(VALUE_SCHEMAS.getDisplayName() + ", " + REQUIRED_ATTRIBUTES.getDisplayName())
              .valid(false)
              .explanation(e.getMessage())
              .build());
    }
    return results;
  }

  @Override
  public void onTrigger(ProcessContext context, ProcessSession session) {
    List<FlowFile> flowFiles = session.get(context.getProperty(RECORDS_PER_REQUEST).asInteger());
    if (flowFiles.isEmpty()) {
      return;
    }
    Map<String, AttributeType> types =
        AttributeType.parse(mapper, context.getProperty(ATTRIBUTE_TYPES).getValue());
    EntityMapper entityMapper =
        new EntityMapper(
            mapper,
            context.getProperty(DATASET_ID).getValue(),
            context.getProperty(ENTITY_TYPE).getValue(),
            context.getProperty(ENTITY_ID_FIELD).getValue(),
            context.getProperty(CONTEXT_URL).getValue(),
            types,
            context.getProperty(OBSERVED_AT_FIELD).getValue());
    ValueSchemas valueSchemas =
        ValueSchemas.parse(
            mapper,
            context.getProperty(VALUE_SCHEMAS).getValue(),
            context.getProperty(REQUIRED_ATTRIBUTES).getValue());
    Duration patternTimeout = context.getProperty(PATTERN_TIMEOUT).asDuration();

    ArrayNode entities = mapper.createArrayNode();
    List<Pending> pending = new ArrayList<>();
    for (FlowFile flowFile : flowFiles) {
      try {
        ObjectNode entity = entityMapper.toEntity(read(session, flowFile));
        valueSchemas.check(entity, types, patternTimeout);
        entities.add(entity);
        pending.add(new Pending(flowFile, entity.get("id").asText()));
      } catch (IOException | IllegalArgumentException e) {
        session.transfer(fail(session, flowFile, e.getMessage()), FAILURE);
      }
    }
    if (pending.isEmpty()) {
      return;
    }
    send(context, session, entities, pending);
  }

  private void send(
      ProcessContext context, ProcessSession session, ArrayNode entities, List<Pending> pending) {
    NgsiLdClient client =
        new NgsiLdClient(
            context
                .getProperty(WEB_CLIENT_SERVICE)
                .asControllerService(WebClientServiceProvider.class)
                .getWebClientService(),
            mapper,
            context.getProperty(BROKER_URL).getValue());
    NgsiLdClient.Exchange exchange;
    try {
      exchange = client.upsert(mapper.writeValueAsBytes(entities));
    } catch (IOException e) {
      getLogger().warn("The upsert request to {} did not complete", client.upsertUri(), e);
      retryAll(context, session, pending, "the upsert request did not complete: " + e.getMessage());
      return;
    }

    int status = exchange.status();
    if (status == MULTI_STATUS) {
      routeMultiStatus(session, pending, exchange.body());
    } else if (status >= 200 && status < 300) {
      for (Pending item : pending) {
        session.transfer(item.flowFile(), SUCCESS);
      }
    } else if (status >= 500 || status == 408 || status == 429) {
      getLogger().warn("The broker answered the upsert with {}", status);
      retryAll(context, session, pending, exchange.reason());
    } else {
      failAll(session, pending, exchange.reason());
    }
  }

  /** Routes each record by the errors[].entityId of a 207 answer. */
  private void routeMultiStatus(ProcessSession session, List<Pending> pending, JsonNode body) {
    Map<String, String> errors = new HashMap<>();
    JsonNode list = body == null ? null : body.get("errors");
    if (list != null && list.isArray()) {
      for (JsonNode error : list) {
        JsonNode entityId = error.get("entityId");
        if (entityId != null && entityId.isTextual()) {
          errors.put(entityId.asText(), NgsiLdClient.Exchange.problem(error.get("error"), 207));
        }
      }
    }
    for (Pending item : pending) {
      String reason = errors.get(item.entityId());
      if (reason == null) {
        session.transfer(item.flowFile(), SUCCESS);
      } else {
        session.transfer(fail(session, item.flowFile(), reason), FAILURE);
      }
    }
  }

  private static void failAll(ProcessSession session, List<Pending> pending, String reason) {
    for (Pending item : pending) {
      session.transfer(fail(session, item.flowFile(), reason), FAILURE);
    }
  }

  /**
   * Routes each record to retry and counts the retries. A record that already went to retry Max
   * Retries times goes to failure, so that a broker that stays down does not hold it forever.
   */
  private static void retryAll(
      ProcessContext context, ProcessSession session, List<Pending> pending, String reason) {
    int maxRetries = context.getProperty(MAX_RETRIES).asInteger();
    for (Pending item : pending) {
      int retries = retryCount(item.flowFile());
      if (retries >= maxRetries) {
        session.transfer(
            fail(session, item.flowFile(), reason + " (gave up after " + retries + " retries)"),
            FAILURE);
      } else {
        FlowFile described =
            session.putAttribute(
                fail(session, item.flowFile(), reason), RETRY_COUNT, Integer.toString(retries + 1));
        session.transfer(session.penalize(described), RETRY);
      }
    }
  }

  /** The retries so far; a missing or unreadable count is 0. */
  private static int retryCount(FlowFile flowFile) {
    String count = flowFile.getAttribute(RETRY_COUNT);
    if (count == null) {
      return 0;
    }
    try {
      return Math.max(0, Integer.parseInt(count.trim()));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private JsonNode read(ProcessSession session, FlowFile flowFile) throws IOException {
    try (InputStream content = session.read(flowFile)) {
      return mapper.readTree(content);
    }
  }

  private static FlowFile fail(ProcessSession session, FlowFile flowFile, String message) {
    return session.putAttribute(flowFile, ERROR_MESSAGE, message == null ? "" : message);
  }

  /** A record that went into the request, with the id its answer is matched by. */
  private record Pending(FlowFile flowFile, String entityId) {}
}
