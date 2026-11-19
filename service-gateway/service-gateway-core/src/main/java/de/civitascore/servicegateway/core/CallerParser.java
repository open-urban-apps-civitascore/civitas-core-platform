package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.Caller;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the caller from {@code X-Userinfo}. APISIX sets the header after its token check with the
 * claims as Base64 JSON (plugin {@code openid-connect}). The gateway checks no token.
 */
final class CallerParser {

  /** Header that APISIX sets. */
  static final String HEADER = "X-Userinfo";

  private static final TypeReference<Map<String, Object>> CLAIMS = new TypeReference<>() {};

  private final JsonMapper jsonMapper;

  CallerParser(JsonMapper jsonMapper) {
    this.jsonMapper = jsonMapper;
  }

  /**
   * Parses the header.
   *
   * @param header value of {@code X-Userinfo}, or {@code null}
   * @return the caller, or {@code null} when the header is missing or malformed or has no {@code
   *     sub}
   */
  Caller parse(String header) {
    if (header == null || header.isBlank()) {
      return null;
    }
    byte[] json;
    try {
      json = Base64.getDecoder().decode(header.trim());
    } catch (IllegalArgumentException standardFailed) {
      try {
        json = Base64.getUrlDecoder().decode(header.trim());
      } catch (IllegalArgumentException urlFailed) {
        return null;
      }
    }
    Map<String, Object> claims;
    try {
      claims = jsonMapper.readValue(new String(json, StandardCharsets.UTF_8), CLAIMS);
    } catch (JacksonException e) {
      return null;
    }
    if (claims == null || !(claims.get("sub") instanceof String sub) || sub.isBlank()) {
      return null;
    }
    // A claim with the value null (for example "email": null) is a claim that is not there.
    Map<String, Object> present = new LinkedHashMap<>();
    claims.forEach(
        (name, value) -> {
          if (name != null && value != null) {
            present.put(name, value);
          }
        });
    try {
      return new Caller(sub, present);
    } catch (RuntimeException e) {
      return null;
    }
  }
}
