/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.connectiontest;

import static de.civitascore.configadapter.connector.ConnectorValues.objectOrEmpty;
import static de.civitascore.configadapter.connector.ConnectorValues.trimmedString;

import de.civitascore.configadapter.connector.ConnectorValues;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

/**
 * Runs the named API call of an HTTP connector once and returns its status code and body. A
 * redirect is not followed, and the body is read up to the preview limit.
 */
final class HttpProber implements ConnectionProber {

  /** The connect timeout of the pipeline's web client. */
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

  private static final char[] HEX = "0123456789ABCDEF".toCharArray();

  /** Media types of text that are not {@code text/*}, {@code +json} or {@code +xml}. */
  private static final Set<String> TEXT_TYPES =
      Set.of(
          "application/json",
          "application/xml",
          "application/javascript",
          "application/yaml",
          "application/x-yaml",
          "application/csv",
          "application/x-ndjson");

  /** Content encodings whose body the preview can show. */
  private static final Set<String> DECODABLE_ENCODINGS =
      Set.of("identity", "gzip", "x-gzip", "deflate");

  private final DestinationCheck guard;
  private final Duration timeout;

  HttpProber(DestinationCheck guard, Duration timeout) {
    this.guard = guard;
    this.timeout = timeout;
  }

  @Override
  public String connectionType() {
    return "http";
  }

  @Override
  @SuppressWarnings("PMD.CloseResource") // shutdownNow() in finally; close() waits for a hang
  public ProbeResult probe(Map<String, Object> connector, String apiCall, Cancellation cancellation)
      throws ConnectionTestFailure {
    Map<String, Object> authentication = objectOrEmpty(connector.get("authentication"));
    Authentication type = Authentication.read(authentication);
    Map<String, Object> call = apiCall(connector, apiCall);
    Method method = Method.read(call);
    String body = method.body(call);
    ParameterLocation apiTokenIn =
        type == Authentication.API_TOKEN ? apiTokenIn(authentication) : null;
    if (apiTokenIn == ParameterLocation.QUERY) {
      call = withQueryParameter(call, apiToken(authentication));
    }
    URI uri = uri(trimmedString(connector.get("baseUrl")), call);
    guard.check(uri.getHost());
    if (type != Authentication.NONE && !"https".equalsIgnoreCase(uri.getScheme())) {
      throw ConnectionTestFailure.invalid("Authentication needs an https base URL.");
    }
    URI tokenUri = type == Authentication.OAUTH2 ? tokenUri(authentication) : null;

    HttpClient client = client(type, authentication);
    cancellation.register(client::shutdownNow);
    long deadline = System.nanoTime() + timeout.toNanos();
    try {
      Map.Entry<String, String> header =
          switch (type) {
            case NONE, CLIENT_CERTIFICATE -> null;
            case BASIC -> Map.entry("Authorization", "Basic " + credential(authentication));
            case BEARER_TOKEN ->
                Map.entry("Authorization", "Bearer " + required(authentication, "token"));
            case API_TOKEN ->
                apiTokenIn == ParameterLocation.HEADER ? apiToken(authentication) : null;
            case OAUTH2 ->
                Map.entry(
                    "Authorization",
                    "Bearer " + accessToken(client, tokenUri, authentication, deadline));
          };
      List<String> credentials = sentCredentials(authentication, apiTokenIn, header);
      HttpResponse<InputStream> response =
          send(client, request(uri, call, method, body, header), "The API", deadline);
      return result(response, credentials);
    } finally {
      // close() would wait for an exchange that hangs; the answer is read by now.
      client.shutdownNow();
    }
  }

  private URI tokenUri(Map<String, Object> oauth2) throws ConnectionTestFailure {
    URI tokenUri = ClientCredentialsGrant.tokenUri(required(oauth2, "tokenUrl"));
    guard.check(tokenUri.getHost());
    return tokenUri;
  }

  private static HttpClient client(Authentication type, Map<String, Object> authentication)
      throws ConnectionTestFailure {
    HttpClient.Builder builder =
        HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY);
    if (type == Authentication.CLIENT_CERTIFICATE) {
      builder.sslContext(
          ClientCertificate.tls(
              required(authentication, "certificate"), required(authentication, "privateKey")));
    }
    return builder.build();
  }

  /**
   * Sends a request and waits for its answer until {@code deadline}.
   *
   * @param peer who answers, as the subject of a failure message
   */
  private static HttpResponse<InputStream> send(
      HttpClient client, HttpRequest request, String peer, long deadline)
      throws ConnectionTestFailure {
    try {
      return client
          .sendAsync(request, HttpResponse.BodyHandlers.ofInputStream())
          .get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    } catch (ExecutionException e) {
      throw failure(peer, e);
    } catch (TimeoutException e) {
      throw ConnectionTestFailure.timeout(peer + " did not answer in time.", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw ConnectionTestFailure.timeout("The test was stopped.", e);
    }
  }

  private String accessToken(
      HttpClient client, URI tokenUri, Map<String, Object> oauth2, long deadline)
      throws ConnectionTestFailure {
    HttpRequest request =
        ClientCredentialsGrant.request(
            tokenUri,
            required(oauth2, "clientId"),
            required(oauth2, "clientSecret"),
            Objects.toString(oauth2.get("scope"), ""),
            timeout);
    HttpResponse<InputStream> response = send(client, request, "The token endpoint", deadline);
    byte[] body;
    try (InputStream in = response.body()) {
      body = in.readNBytes(ClientCredentialsGrant.MAX_RESPONSE_BYTES);
    } catch (IOException e) {
      throw new ConnectionTestFailure(
          "The token endpoint answered with HTTP "
              + response.statusCode()
              + ", but the body could not be read: "
              + ConnectionTestFailure.describe(e),
          e);
    }
    return ClientCredentialsGrant.accessToken(response.statusCode(), body);
  }

  private static Map<String, Object> apiCall(Map<String, Object> connector, String name)
      throws ConnectionTestFailure {
    if (name == null || name.isBlank()) {
      throw ConnectionTestFailure.invalid("The test names no API call.");
    }
    if (connector.get("apiCalls") instanceof List<?> calls) {
      for (Object call : calls) {
        if (call instanceof Map<?, ?> candidate && name.equals(candidate.get("name"))) {
          return objectOrEmpty(candidate);
        }
      }
    }
    throw ConnectionTestFailure.invalid("The connector has no API call named '" + name + "'.");
  }

  /**
   * Base URL without a trailing {@code /}, then the path, then the query.
   *
   * @throws ConnectionTestFailure if the result is not an http or https URL with a host
   */
  static URI uri(String baseUrl, Map<String, Object> call) throws ConnectionTestFailure {
    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    String query = query(call.get("queryParameters"));
    URI uri;
    try {
      uri =
          URI.create(base + trimmedString(call.get("path")) + (query.isEmpty() ? "" : "?" + query));
    } catch (IllegalArgumentException e) {
      throw ConnectionTestFailure.invalid("The base URL and path do not form a valid URL.", e);
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!"http".equals(scheme) && !"https".equals(scheme) || uri.getHost() == null) {
      throw ConnectionTestFailure.invalid("The base URL must be an http or https URL with a host.");
    }
    if (uri.getRawUserInfo() != null) {
      throw ConnectionTestFailure.invalid("The base URL must not contain credentials.");
    }
    return uri;
  }

  /**
   * A value of the authentication.
   *
   * @throws ConnectionTestFailure if it is missing or blank
   */
  private static String required(Map<String, Object> authentication, String key)
      throws ConnectionTestFailure {
    Object value = authentication.get(key);
    if (trimmedString(value).isEmpty()) {
      throw ConnectionTestFailure.invalid("The authentication has no '" + key + "'.");
    }
    return String.valueOf(value);
  }

  private static ParameterLocation apiTokenIn(Map<String, Object> apiToken)
      throws ConnectionTestFailure {
    try {
      return ParameterLocation.valueOf(trimmedString(apiToken.get("in")));
    } catch (IllegalArgumentException e) {
      throw ConnectionTestFailure.invalid(
          "The API token must be sent in a QUERY parameter or a HEADER.", e);
    }
  }

  private static Map.Entry<String, String> apiToken(Map<String, Object> apiToken)
      throws ConnectionTestFailure {
    return Map.entry(required(apiToken, "name"), required(apiToken, "value"));
  }

  private static Map<String, Object> withQueryParameter(
      Map<String, Object> call, Map.Entry<String, String> parameter) {
    List<Map<String, Object>> parameters = new ArrayList<>(parameters(call.get("queryParameters")));
    parameters.add(
        Map.<String, Object>of("name", parameter.getKey(), "value", parameter.getValue()));
    Map<String, Object> extended = new HashMap<>(call);
    extended.put("queryParameters", parameters);
    return extended;
  }

  /** The base64 {@code user:password} of a basic authentication. */
  private static String credential(Map<String, Object> basic) {
    String credential = basic.get("username") + ":" + basic.get("password");
    return Base64.getEncoder().encodeToString(credential.getBytes(StandardCharsets.UTF_8));
  }

  private HttpRequest request(
      URI uri,
      Map<String, Object> call,
      Method method,
      String body,
      Map.Entry<String, String> header)
      throws ConnectionTestFailure {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(uri)
            .method(
                method.name(),
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .timeout(timeout);
    try {
      for (Map<String, Object> parameter : parameters(call.get("headers"))) {
        request.header(String.valueOf(parameter.get("name")), valueOf(parameter));
      }
    } catch (IllegalArgumentException e) {
      // The JDK HTTP client puts the header value into this message, so it is not passed on.
      throw ConnectionTestFailure.invalid("The API call has a header that cannot be sent.", e);
    }
    if (header != null) {
      try {
        request.header(header.getKey(), header.getValue());
      } catch (IllegalArgumentException e) {
        throw ConnectionTestFailure.invalid("The authentication cannot be sent as a header.", e);
      }
    }
    return request.build();
  }

  /** The client's failure, with the reason TIMEOUT when the client timed out. */
  static ConnectionTestFailure failure(String peer, ExecutionException failed) {
    String message = peer + " did not answer: " + ConnectionTestFailure.describe(failed.getCause());
    return ConnectionTestFailure.timedOut(failed)
        ? ConnectionTestFailure.timeout(message, failed)
        : new ConnectionTestFailure(message, failed);
  }

  /** The credentials that an API which echoes the request could return. */
  private static List<String> sentCredentials(
      Map<String, Object> authentication,
      ParameterLocation apiTokenIn,
      Map.Entry<String, String> header)
      throws ConnectionTestFailure {
    return apiTokenIn == ParameterLocation.QUERY
        ? inQuery(required(authentication, "value"))
        : credentialOf(header);
  }

  /** The credential an authentication header carries: an Authorization value without scheme. */
  private static List<String> credentialOf(Map.Entry<String, String> header) {
    if (header == null) {
      return List.of();
    }
    String value = header.getValue();
    int space = value.indexOf(' ');
    return List.of(
        "Authorization".equals(header.getKey()) && space > 0 ? value.substring(space + 1) : value);
  }

  /**
   * A token in the query as sent and as an API may decode it; the encoded form first, because it
   * can contain the raw one.
   */
  private static List<String> inQuery(String token) {
    StringBuilder encoded = new StringBuilder();
    encode(token, encoded);
    return List.of(encoded.toString(), token);
  }

  /**
   * An API that echoes the request would return the credentials it sent, which are secrets, or for
   * OAuth 2.0 an access token. JSON may write its {@code /} as {@code \/}, as PHP's {@code
   * json_encode} does by default.
   */
  static String maskCredentials(String text, List<String> credentials) {
    String masked = text;
    for (String credential : credentials) {
      masked =
          masked
              .replace(credential, ResultText.MASK)
              .replace(credential.replace("/", "\\/"), ResultText.MASK);
    }
    return masked;
  }

  private static ProbeResult result(HttpResponse<InputStream> response, List<String> credentials)
      throws ConnectionTestFailure {
    int status = response.statusCode();
    boolean success = status >= 200 && status < 300;
    String message = "The API answered with HTTP " + status + ".";
    if (status >= 300 && status < 400) {
      message += " The pipeline does not follow redirects.";
    }
    Body body = read(response);
    if (success && (body.head().length > 0 || !"identity".equals(body.encoding()))) {
      String unreadable = unreadableByPipeline(body);
      if (unreadable != null) {
        success = false;
        message += " " + unreadable;
      } else if (JsonBody.classify(body.head(), body.truncated()) == JsonBody.NO_RECORDS) {
        message +=
            " The pipeline reads no record from it: it reads JSON objects, alone or in an array.";
      }
    }
    if (body.text() != null) {
      return new ProbeResult(
          success,
          message,
          maskCredentials(body.text(), credentials),
          body.truncated(),
          null,
          status);
    }
    if (body.notShown() != null) {
      message += " " + body.notShown();
    }
    return new ProbeResult(success, message, null, false, null, status);
  }

  /** Why the pipeline cannot read a body, or null if it can. */
  private static String unreadableByPipeline(Body body) {
    if (!"identity".equals(body.encoding())) {
      return "The body is compressed ("
          + body.encoding()
          + "), which the pipeline does not unpack.";
    }
    if (JsonBody.classify(body.head(), body.truncated()) == JsonBody.NOT_JSON) {
      return "The body is not JSON; the pipeline reads JSON only.";
    }
    return null;
  }

  /**
   * Reads beyond the preview limit, to tell whether the body is longer and to keep a secret that
   * crosses the limit whole for masking. The limit applies to the decompressed bytes.
   */
  private static Body read(HttpResponse<InputStream> response) throws ConnectionTestFailure {
    String contentType =
        response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
    String encoding =
        response
            .headers()
            .firstValue("Content-Encoding")
            .map(value -> value.trim().toLowerCase(Locale.ROOT))
            .orElse("identity");
    boolean decodable = DECODABLE_ENCODINGS.contains(encoding);
    byte[] bytes;
    try (InputStream body = response.body()) {
      try {
        bytes =
            (decodable ? decoded(body, encoding) : body)
                .readNBytes(ResultText.MAX_PREVIEW_BYTES + ResultText.MASK_MARGIN);
      } catch (ZipException | EOFException e) {
        // A body labelled gzip or deflate that is something else, or empty.
        return new Body(
            null,
            new byte[0],
            false,
            "It is not valid " + encoding + ", so the test does not show it.",
            encoding);
      }
    } catch (IOException e) {
      throw new ConnectionTestFailure(
          "The API answered with HTTP "
              + response.statusCode()
              + ", but the body could not be read: "
              + ConnectionTestFailure.describe(e),
          e);
    }
    boolean truncated = bytes.length > ResultText.MAX_PREVIEW_BYTES;
    byte[] head = Arrays.copyOf(bytes, Math.min(bytes.length, ResultText.MAX_PREVIEW_BYTES));
    String size = (truncated ? "more than " : "") + head.length + " bytes";
    if (!decodable) {
      return new Body(null, head, truncated, notShown(size + " encoded as " + encoding), encoding);
    }
    if (head.length == 0) {
      return new Body(null, head, false, null, encoding);
    }
    String mediaType = contentType.split(";")[0].trim();
    if (!isText(mediaType, head)) {
      String kind = mediaType.isEmpty() ? "binary data" : mediaType;
      return new Body(null, head, truncated, notShown(size + " of " + kind), encoding);
    }
    return new Body(new String(bytes, charset(contentType)), head, truncated, null, encoding);
  }

  private static String notShown(String what) {
    return "It holds " + what + ", which the test does not show.";
  }

  private static InputStream decoded(InputStream body, String encoding) throws IOException {
    return switch (encoding) {
      case "gzip", "x-gzip" -> new GZIPInputStream(body);
      case "deflate" -> new InflaterInputStream(body);
      default -> body;
    };
  }

  /**
   * Text media types by name, so that an Office document, whose type names "xml", counts as binary.
   * A NUL byte makes any body binary.
   */
  private static boolean isText(String mediaType, byte[] bytes) {
    for (byte b : bytes) {
      if (b == 0) {
        return false;
      }
    }
    return mediaType.isEmpty()
        || mediaType.startsWith("text/")
        || mediaType.endsWith("+json")
        || mediaType.endsWith("+xml")
        || TEXT_TYPES.contains(mediaType);
  }

  private static Charset charset(String contentType) {
    for (String part : contentType.split(";")) {
      String trimmed = part.trim();
      if (trimmed.startsWith("charset=")) {
        String name = trimmed.substring("charset=".length()).replace("\"", "");
        try {
          return Charset.forName(name);
        } catch (IllegalArgumentException e) {
          return StandardCharsets.UTF_8;
        }
      }
    }
    return StandardCharsets.UTF_8;
  }

  /** The parameters in their order; an entry that is not an object is skipped. */
  private static List<Map<String, Object>> parameters(Object value) {
    if (!(value instanceof List<?> list)) {
      return List.of();
    }
    return list.stream().filter(Map.class::isInstance).map(ConnectorValues::objectOrEmpty).toList();
  }

  private static String valueOf(Map<String, Object> parameter) {
    return Optional.ofNullable(parameter.get("value")).map(String::valueOf).orElse("");
  }

  /** Joins the parameters in their order, each name and value percent-encoded byte for byte. */
  private static String query(Object parameters) {
    StringBuilder query = new StringBuilder();
    for (Map<String, Object> parameter : parameters(parameters)) {
      if (!query.isEmpty()) {
        query.append('&');
      }
      encode(String.valueOf(parameter.get("name")), query);
      query.append('=');
      encode(valueOf(parameter), query);
    }
    return query.toString();
  }

  /** Percent-encodes all but the unreserved characters of RFC 3986, so a space is {@code %20}. */
  static void encode(String text, StringBuilder out) {
    for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
      int c = b & 0xFF;
      if (unreserved(c)) {
        out.append((char) c);
      } else {
        out.append('%').append(HEX[c >> 4]).append(HEX[c & 0xF]);
      }
    }
  }

  private static boolean unreserved(int c) {
    return (c >= 'A' && c <= 'Z')
        || (c >= 'a' && c <= 'z')
        || (c >= '0' && c <= '9')
        || c == '-'
        || c == '.'
        || c == '_'
        || c == '~';
  }

  /**
   * The start of a response body.
   *
   * @param text the body as text, or null if it is not text
   * @param head the first bytes of the body, unpacked if it is compressed
   * @param truncated whether the body is longer than {@code head}
   * @param notShown why a body that is not text is not shown, or null
   * @param encoding the content encoding the server sent, {@code identity} if none
   */
  private record Body(
      String text, byte[] head, boolean truncated, String notShown, String encoding) {}

  /** The {@code type} of a connector's authentication. */
  private enum Authentication {
    NONE,
    BASIC,
    BEARER_TOKEN,
    API_TOKEN,
    OAUTH2,
    CLIENT_CERTIFICATE;

    /** Absent is NONE. */
    static Authentication read(Map<String, Object> authentication) throws ConnectionTestFailure {
      String type = trimmedString(authentication.get("type"));
      try {
        return type.isEmpty() ? NONE : valueOf(type);
      } catch (IllegalArgumentException e) {
        throw ConnectionTestFailure.invalid(
            "Authentication type '" + type + "' cannot be tested.", e);
      }
    }
  }

  /** The {@code method} of an API call, whether the test sends it, and whether it has a body. */
  private enum Method {
    GET(true, false),
    POST(true, true),
    PATCH(false, true),
    PUT(false, true),
    DELETE(false, false);

    /** Whether the test sends the request; the others could change data at the API. */
    private final boolean probed;

    private final boolean allowsBody;

    Method(boolean probed, boolean allowsBody) {
      this.probed = probed;
      this.allowsBody = allowsBody;
    }

    /** Absent is GET. */
    static Method read(Map<String, Object> call) throws ConnectionTestFailure {
      String method = trimmedString(call.get("method"));
      Method read;
      try {
        read = method.isEmpty() ? GET : valueOf(method);
      } catch (IllegalArgumentException e) {
        throw ConnectionTestFailure.invalid("Method '" + method + "' cannot be tested.", e);
      }
      if (!read.probed) {
        throw ConnectionTestFailure.invalid(
            "The connection test sends only GET and POST. It does not send "
                + read
                + ", because that could change data at the API.");
      }
      return read;
    }

    /** The body of the call, or null for none; a blank body is none. */
    String body(Map<String, Object> call) throws ConnectionTestFailure {
      String body = call.get("body") instanceof String text && !text.isBlank() ? text : null;
      if (body != null && !allowsBody) {
        throw ConnectionTestFailure.invalid(
            "The API call has a body, which " + this + " never sends.");
      }
      return body;
    }
  }

  private enum ParameterLocation {
    QUERY,
    HEADER
  }
}
