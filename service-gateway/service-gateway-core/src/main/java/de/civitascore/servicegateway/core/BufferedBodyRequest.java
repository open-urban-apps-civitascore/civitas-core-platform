package de.civitascore.servicegateway.core;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import org.springframework.http.MediaType;

/** A request whose body was read into memory within the route limit. */
final class BufferedBodyRequest extends HttpServletRequestWrapper {
  static final Set<String> METHODS_WITH_BODY = Set.of("POST", "PUT", "PATCH", "DELETE");

  /** Maximum query and form values together, as the Tomcat default. */
  static final int MAX_FORM_PARAMETERS = 1000;

  /**
   * Reads the body up to the limit, so that the module code never sees a body above it.
   *
   * @return a request with the buffered body, or {@code null} when the body is above the limit
   */
  static BufferedBodyRequest read(HttpServletRequest request, long limit) throws IOException {
    long declared = request.getContentLengthLong();
    if (declared > limit) {
      return null;
    }
    if (declared >= 0 && declared <= Integer.MAX_VALUE) {
      // The length is known and within the limit: read into one array of that size.
      // (readNBytes(int) would read in pieces and copy them into a new array.)
      byte[] body = new byte[(int) declared];
      int total = 0;
      try (InputStream in = request.getInputStream()) {
        total = in.readNBytes(body, 0, body.length);
      }
      return new BufferedBodyRequest(
          request, total == body.length ? body : java.util.Arrays.copyOf(body, total));
    }
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (InputStream in = request.getInputStream()) {
      byte[] chunk = new byte[8192];
      long total = 0;
      int read;
      while ((read = in.read(chunk)) != -1) {
        total += read;
        if (total > limit) {
          return null;
        }
        buffer.write(chunk, 0, read);
      }
    }
    return new BufferedBodyRequest(request, buffer.toByteArray());
  }

  private final byte[] body;
  private Map<String, String[]> parameters;

  BufferedBodyRequest(HttpServletRequest request, byte[] body) {
    super(request);
    this.body = body;
  }

  @Override
  public ServletInputStream getInputStream() {
    ByteArrayInputStream in = new ByteArrayInputStream(body);
    return new ServletInputStream() {
      @Override
      public boolean isFinished() {
        return in.available() == 0;
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void setReadListener(ReadListener listener) {
        throw new UnsupportedOperationException("Asynchronous read is not supported");
      }

      @Override
      public int read() {
        return in.read();
      }

      @Override
      public int read(byte[] b, int off, int len) {
        return in.read(b, off, len);
      }
    };
  }

  @Override
  public BufferedReader getReader() {
    String encoding = getCharacterEncoding();
    Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
    return new BufferedReader(new InputStreamReader(getInputStream(), charset));
  }

  @Override
  public String getParameter(String name) {
    String[] values = parameters().get(name);
    return values == null || values.length == 0 ? null : values[0];
  }

  @Override
  public Map<String, String[]> getParameterMap() {
    return parameters();
  }

  @Override
  public Enumeration<String> getParameterNames() {
    return Collections.enumeration(parameters().keySet());
  }

  @Override
  public String[] getParameterValues(String name) {
    return parameters().get(name);
  }

  /**
   * Checks a form body (POST, PUT, PATCH, DELETE) once, before Spring parses it, so that an invalid
   * form gets 400 from the core and not an error or a full heap later. Spring parses the forms of
   * PUT, PATCH and DELETE itself ({@code FormContentFilter}), without a limit.
   *
   * @return false when the query and the form together have more than {@link #MAX_FORM_PARAMETERS}
   *     values, the charset is unknown, or an escape is bad
   */
  boolean formValid() {
    if (!isForm()) {
      return true;
    }
    try {
      int queryValues = 0;
      for (String[] values : super.getParameterMap().values()) {
        queryValues += values.length;
      }
      Charset charset = charset();
      // Count first, so that a form with too many values costs no memory. Count in the text of
      // the charset of the request: in some charsets (for example IBM037) '&' is not the byte 0x26.
      if (queryValues + countPairs(new String(body, charset)) > MAX_FORM_PARAMETERS) {
        return false;
      }
      formPairs(charset, (name, value) -> {});
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * The query parameters, and for a form POST also the parameters of the buffered body. The
   * container cannot parse the form itself any more, because the core has read the body. For PUT,
   * PATCH and DELETE, Spring adds the form parameters itself.
   */
  private Map<String, String[]> parameters() {
    if (parameters == null) {
      Map<String, List<String>> merged = new LinkedHashMap<>();
      super.getParameterMap()
          .forEach(
              (name, values) ->
                  merged.computeIfAbsent(name, k -> new ArrayList<>()).addAll(List.of(values)));
      if (isForm() && "POST".equals(getMethod())) {
        formPairs(
            charset(),
            (name, value) -> merged.computeIfAbsent(name, k -> new ArrayList<>()).add(value));
      }
      Map<String, String[]> result = new LinkedHashMap<>();
      merged.forEach((name, values) -> result.put(name, values.toArray(String[]::new)));
      parameters = Collections.unmodifiableMap(result);
    }
    return parameters;
  }

  /** Counts the pairs that are not empty, as {@code formPairs} decodes them. */
  private static int countPairs(String text) {
    int pairs = 0;
    boolean inPair = false;
    for (int i = 0; i < text.length(); i++) {
      if (text.charAt(i) == '&') {
        inPair = false;
      } else if (!inPair) {
        inPair = true;
        pairs++;
      }
    }
    return pairs;
  }

  /** Decodes the pairs of the body; a bad escape throws {@link IllegalArgumentException}. */
  private void formPairs(Charset charset, BiConsumer<String, String> sink) {
    for (String pair : new String(body, charset).split("&")) {
      if (pair.isEmpty()) {
        continue;
      }
      int equals = pair.indexOf('=');
      String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals), charset);
      String value = equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1), charset);
      sink.accept(name, value);
    }
  }

  /** The charset of the request; an unknown one throws {@link IllegalArgumentException}. */
  private Charset charset() {
    // From the Content-Type itself: the container gives no name for an unknown charset.
    String contentType = getContentType();
    String declared =
        contentType == null ? null : MediaType.parseMediaType(contentType).getParameter("charset");
    if (declared != null) {
      return Charset.forName(declared.replace("\"", ""));
    }
    String encoding = getCharacterEncoding();
    return encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
  }

  private boolean isForm() {
    String contentType = getContentType();
    if (!METHODS_WITH_BODY.contains(getMethod()) || contentType == null) {
      return false;
    }
    // The type without its parameters: a bad charset must still count as a form, so that the
    // core answers 400 and not the framework later.
    String type = contentType.split(";", 2)[0].trim();
    return MediaType.APPLICATION_FORM_URLENCODED_VALUE.equalsIgnoreCase(type);
  }

  @Override
  public int getContentLength() {
    return body.length;
  }

  @Override
  public long getContentLengthLong() {
    return body.length;
  }
}
