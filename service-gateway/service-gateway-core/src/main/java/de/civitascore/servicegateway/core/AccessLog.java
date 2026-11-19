package de.civitascore.servicegateway.core;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.Caller;
import de.civitascore.servicegateway.api.Operation;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.owasp.encoder.Encode;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;

/**
 * Access log of the gateway, with the logger name {@code civitas.access}. One entry for each
 * request on an authenticated route, each optional request with a caller, and each write, including
 * an anonymous write. For a write, the entries are the audit entries (spec 2649, section 3). An
 * entry never contains a token, a header, a query string or a body.
 *
 * <p>A write gets two entries: {@code started} before the module code and the result after it. When
 * the {@code started} entry cannot be written, the write gets 503 and the module code does not run
 * (edge case "audit entry cannot be written").
 *
 * <p>The entries do not go through the Logback appenders: Logback catches the errors of its
 * appenders, reports only the first ones, and {@link PrintStream} hides the errors of stdout. So
 * this class encodes each entry with the structured log encoder of Spring Boot (the same JSON
 * format as the other log entries), writes it to stdout itself and checks {@link
 * PrintStream#checkError()}. An error of stdout stays until the restart.
 *
 * <p>Limit: when stdout blocks (for example a full pipe), the write of an entry waits, and so does
 * its request: a write, and also a request with a caller that gets an entry.
 */
public final class AccessLog {

  /** Name of the logger in the entries. */
  public static final String LOGGER = "civitas.access";

  private static final String FORMAT_PROPERTY = "logging.structured.format.console";
  private static final String NO_ENCODER =
      "the access log did not start. Writes get 503 until a restart.";
  private static final String STDOUT_FAILED =
      "stdout reports an error, so the access log cannot be written. Writes get 503 and liveness"
          + " is down until a restart.";
  private static final String NOT_ENCODED =
      "an access log entry cannot be encoded. A write with such an entry gets 503.";

  /** Result of a request. */
  enum Result {
    /** A write is about to run the module code. Written before the module code. */
    STARTED,
    OK,
    UNAUTHENTICATED,
    /** Method or origin not allowed on the route, or the scope header is missing or invalid. */
    REJECTED,
    ERROR
  }

  private final Object lock = new Object();
  private final Set<String> reportedFailures = ConcurrentHashMap.newKeySet();
  private volatile StructuredLogEncoder encoder;

  /**
   * One entry.
   *
   * @param correlationId correlation id; written through the MDC
   * @param callerId caller id or {@code anonymous}
   * @param module module name, or {@code null} when no route matched
   * @param route route pattern, or {@code null}
   * @param method HTTP method
   * @param operation Operation, lower case
   * @param scopes {@code *} or the number of allowed scope ids, or {@code null} when the module did
   *     not read the scopes
   * @param pools number of allowed pool ids, or {@code null}
   * @param result result
   * @param status HTTP status
   * @param durationMillis duration
   */
  record Entry(
      String correlationId,
      String callerId,
      String module,
      String route,
      String method,
      String operation,
      String scopes,
      Integer pools,
      Result result,
      int status,
      long durationMillis) {}

  /** Every authenticated request, optional request with a caller, and write needs an entry. */
  static boolean required(ResolvedRoute route, String method, Caller caller) {
    return route.accessMode() == AccessMode.AUTHENTICATED
        || route.operation(method) == Operation.WRITE
        || (route.accessMode() == AccessMode.OPTIONAL && !caller.isAnonymous());
  }

  static Entry entry(
      ResolvedRoute route,
      String method,
      Caller caller,
      String correlationId,
      RequestState state,
      Result result,
      int status,
      long start) {
    return new Entry(
        correlationId,
        caller.id(),
        route.module(),
        route.pattern().getPatternString(),
        method,
        route.operation(method).name().toLowerCase(Locale.ROOT),
        scopes(state),
        state == null || state.scopes() == null ? null : state.scopes().poolIds().size(),
        result,
        status,
        (System.nanoTime() - start) / 1_000_000);
  }

  /** {@code *} or the number of scope ids; never the ids. */
  private static String scopes(RequestState state) {
    if (state == null || state.scopes() == null) {
      return null;
    }
    AllowedScopes.Scopes scopes = state.scopes();
    return scopes.all() ? "*" : Integer.toString(scopes.scopeIds().size());
  }

  /**
   * Writes an entry. A failure does not stop the request; a write checks its {@code started} entry
   * with {@link #writeStarted(Entry)}.
   *
   * @param entry the entry
   */
  void write(Entry entry) {
    append(entry);
  }

  /**
   * Writes the {@code started} entry of a write, before the module code.
   *
   * @param entry the entry; its result must be {@link Result#STARTED}
   * @return true when the entry was written; false when the write must not run
   */
  boolean writeStarted(Entry entry) {
    return append(entry);
  }

  private boolean append(Entry entry) {
    synchronized (lock) {
      StructuredLogEncoder current = encoder;
      PrintStream out = System.out;
      if (current == null) {
        reportFailure(NO_ENCODER);
        return false;
      }
      if (out.checkError()) {
        reportFailure(STDOUT_FAILED);
        return false;
      }
      byte[] bytes;
      try {
        bytes = current.encode(event(entry));
      } catch (RuntimeException e) {
        reportFailure(NOT_ENCODED);
        return false;
      }
      out.write(bytes, 0, bytes.length);
      out.flush();
      if (out.checkError()) {
        reportFailure(STDOUT_FAILED);
        return false;
      }
      return true;
    }
  }

  private static LoggingEvent event(Entry entry) {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    LoggingEvent event = new LoggingEvent();
    event.setLoggerContext(context);
    event.setLoggerName(LOGGER);
    event.setLevel(Level.INFO);
    event.setThreadName(Thread.currentThread().getName());
    event.setInstant(Instant.now());
    event.setMessage("access");
    // Only the correlation id from the MDC: an MDC key of a module with the name of a field
    // (for example "route") would make the structured writer reject the entry (duplicate key).
    event.setMDCPropertyMap(
        entry.correlationId() == null
            ? Map.of()
            : Map.of(GatewayFilter.MDC_CORRELATION_ID, entry.correlationId()));
    event.addKeyValuePair(new KeyValuePair("caller", Encode.forJava(entry.callerId())));
    event.addKeyValuePair(new KeyValuePair("module", entry.module()));
    event.addKeyValuePair(new KeyValuePair("route", entry.route()));
    event.addKeyValuePair(new KeyValuePair("method", Encode.forJava(entry.method())));
    event.addKeyValuePair(new KeyValuePair("operation", entry.operation()));
    event.addKeyValuePair(
        new KeyValuePair("result", entry.result().name().toLowerCase(Locale.ROOT)));
    if (entry.result() != Result.STARTED) {
      event.addKeyValuePair(new KeyValuePair("status", entry.status()));
      event.addKeyValuePair(new KeyValuePair("durationMs", entry.durationMillis()));
    }
    if (entry.scopes() != null) {
      event.addKeyValuePair(new KeyValuePair("scopes", entry.scopes()));
    }
    if (entry.pools() != null) {
      event.addKeyValuePair(new KeyValuePair("pools", entry.pools()));
    }
    return event;
  }

  /**
   * Creates the encoder at the start of the gateway. Spring Boot puts its environment into the
   * Logback context when it starts the logging; the encoder needs it.
   *
   * @param environment the environment of the application
   * @throws GatewayStartException when no structured log format is set or the encoder cannot start
   */
  void start(Environment environment) {
    String format = environment.getProperty(FORMAT_PROPERTY);
    if (format == null || format.isBlank()) {
      throw new GatewayStartException(
          "The access log needs a structured log format: set "
              + FORMAT_PROPERTY
              + " (for example ecs)");
    }
    try {
      LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
      StructuredLogEncoder created = new StructuredLogEncoder();
      created.setContext(context);
      created.setFormat(format);
      created.setCharset(StandardCharsets.UTF_8);
      created.start();
      encoder = created;
    } catch (RuntimeException e) {
      throw new GatewayStartException(
          "The access log cannot start with the log format '" + format + "': " + e.getMessage());
    }
  }

  /**
   * Tells if the access log cannot write any more: stdout reported an error, or the encoder did not
   * start. Liveness uses it, so that Kubernetes restarts the pod.
   *
   * @return true when writes get 503 until a restart
   */
  boolean failed() {
    return encoder == null || System.out.checkError();
  }

  private void reportFailure(String reason) {
    if (reportedFailures.add(reason)) {
      // stdout can fail, so stderr is the only sure way to tell the Operator.
      System.err.println("Service gateway: " + reason);
    }
  }
}
