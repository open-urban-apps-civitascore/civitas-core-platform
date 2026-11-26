package de.civitascore.portal.security;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Makes sure the backend executes only the body values OPA decided on.
 *
 * <p>The gateway copies allow-listed body fields into the {@value #HEADER_NAME} header and OPA
 * authorizes the request on them (authz/rego/policy/facts_rules.rego), on routes whose entry in
 * data.json names a facts rule. Call it only on such routes: elsewhere the header proves that the
 * gateway saw the value, not that OPA decided on it. This component compares the value a service is
 * about to execute with that header. It never reads permissions: a missing or unusable header, or a
 * different value, is rejected with 403.
 */
@Slf4j
@Component
public class RequestFactsVerifier {

  /** Set by the gateway plugin civitas-request-facts on every request. */
  public static final String HEADER_NAME = "x-civitas-request-facts";

  private static final int VERSION = 1;

  private final HttpServletRequest request;
  private final ObjectMapper objectMapper;

  public RequestFactsVerifier(HttpServletRequest request, ObjectMapper objectMapper) {
    this.request = request;
    this.objectMapper = objectMapper;
  }

  /**
   * The executed id must be the one OPA saw. A field the body lacked counts as {@code null}.
   *
   * @throws AccessDeniedException if the facts are unusable or carry a different value
   */
  public void requireUuid(String pointer, UUID executed) {
    JsonNode fact = facts().get(pointer);
    if (!Objects.equals(toUuid(pointer, fact), executed)) {
      throw reject(pointer, "differs from the authorized value");
    }
  }

  /**
   * As {@link #requireUuid}, and the body must have contained the field, also as {@code null}.
   *
   * @throws AccessDeniedException if the field is absent or {@link #requireUuid} rejects
   */
  public void requirePresentUuid(String pointer, UUID executed) {
    if (!facts().has(pointer)) {
      throw reject(pointer, "is missing");
    }
    requireUuid(pointer, executed);
  }

  /**
   * The executed id must be the one OPA saw. When the body lacked the field, OPA checked nothing,
   * so the executed id must equal the stored one.
   *
   * @throws AccessDeniedException if the facts are unusable or the id differs
   */
  public void requireUuidOrUnchanged(String pointer, UUID executed, UUID stored) {
    JsonNode facts = facts();
    UUID expected = facts.has(pointer) ? toUuid(pointer, facts.get(pointer)) : stored;
    if (!Objects.equals(expected, executed)) {
      throw reject(pointer, "differs from the authorized value");
    }
  }

  /**
   * The executed ids must be the ones OPA saw, in any order. When the body lacked the field or sent
   * {@code null}, OPA checked no ids, so the executed ids must equal the stored ones.
   *
   * @throws AccessDeniedException if the facts are unusable or the ids differ
   */
  public void requireUuidsOrUnchanged(
      String pointer, Collection<UUID> executed, Collection<UUID> stored) {
    JsonNode fact = facts().get(pointer);
    Set<UUID> expected =
        fact == null || fact.isNull() ? new HashSet<>(stored) : toUuidSet(pointer, fact);
    if (!expected.equals(new HashSet<>(executed))) {
      throw reject(pointer, "differs from the authorized value");
    }
  }

  private JsonNode facts() {
    String header = request.getHeader(HEADER_NAME);
    if (header == null) {
      throw reject(HEADER_NAME, "is missing");
    }
    JsonNode document = decode(header).orElseThrow(() -> reject(HEADER_NAME, "is unreadable"));
    JsonNode facts = document.get("facts");
    String status = document.path("status").asString("");
    if (document.path("v").asInt(-1) != VERSION
        || !"ok".equals(status)
        || facts == null
        || !facts.isObject()) {
      throw reject(HEADER_NAME, "is not usable (status " + Encode.forJava(status) + ")");
    }
    return facts;
  }

  private Optional<JsonNode> decode(String header) {
    try {
      byte[] json = Base64.getUrlDecoder().decode(header);
      return Optional.ofNullable(objectMapper.readTree(new String(json, StandardCharsets.UTF_8)));
    } catch (IllegalArgumentException | JacksonException e) {
      return Optional.empty();
    }
  }

  private UUID toUuid(String pointer, JsonNode fact) {
    if (fact == null || fact.isNull()) {
      return null;
    }
    if (!fact.isString()) {
      throw reject(pointer, "is not an id");
    }
    try {
      return UUID.fromString(fact.asString());
    } catch (IllegalArgumentException e) {
      throw reject(pointer, "is not an id");
    }
  }

  private Set<UUID> toUuidSet(String pointer, JsonNode fact) {
    if (!fact.isArray()) {
      throw reject(pointer, "is not a list");
    }
    Set<UUID> ids = new HashSet<>();
    for (JsonNode item : fact) {
      UUID id = toUuid(pointer, item);
      if (id == null) {
        throw reject(pointer, "is not an id");
      }
      ids.add(id);
    }
    return ids;
  }

  private AccessDeniedException reject(String subject, String reason) {
    log.warn(
        "Request facts rejected on {} {}: {} {}",
        request.getMethod(),
        Encode.forJava(request.getRequestURI()),
        Encode.forJava(subject),
        reason);
    return new AccessDeniedException("Request facts " + subject + " " + reason);
  }
}
