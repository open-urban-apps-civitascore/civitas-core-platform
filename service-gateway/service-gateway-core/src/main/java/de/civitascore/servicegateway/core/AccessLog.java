package de.civitascore.servicegateway.core;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import java.util.Iterator;
import java.util.Locale;
import org.owasp.encoder.Encode;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;

/**
 * Access log of the gateway under the logger {@code civitas.access}. One entry for each request on
 * a route with a caller, also when the caller is missing. For a write, the entry is the audit entry
 * (spec 2649, section 3). The entry never contains a token, a header, a query string or a body.
 */
public final class AccessLog {

  /** Name of the logger. */
  public static final String LOGGER = "civitas.access";

  private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(LOGGER);

  /** Result of a request. */
  enum Result {
    OK,
    UNAUTHENTICATED,
    ERROR
  }

  /**
   * One entry.
   *
   * @param correlationId correlation id; written through the MDC
   * @param callerId caller id or {@code anonymous}
   * @param module module name, or {@code null} when no route matched
   * @param route route pattern, or {@code null}
   * @param method HTTP method
   * @param operation Operation, lower case
   * @param listRule rule of the list query, or {@code null}
   * @param listSize number of entries in the list, or {@code null}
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
      String listRule,
      Integer listSize,
      Result result,
      int status,
      long durationMillis) {}

  /**
   * Writes an entry.
   *
   * @param entry the entry
   */
  void write(Entry entry) {
    LoggingEventBuilder event =
        // The correlation id comes from the MDC (key "correlationId"). Adding it here as well
        // makes the structured writer drop the whole entry (duplicate key).
        LOG.atInfo()
            .addKeyValue("caller", Encode.forJava(entry.callerId()))
            .addKeyValue("module", entry.module())
            .addKeyValue("route", entry.route())
            .addKeyValue("method", entry.method())
            .addKeyValue("operation", entry.operation())
            .addKeyValue("result", entry.result().name().toLowerCase(Locale.ROOT))
            .addKeyValue("status", entry.status())
            .addKeyValue("durationMs", entry.durationMillis());
    if (entry.listRule() != null) {
      event = event.addKeyValue("listRule", entry.listRule());
    }
    if (entry.listSize() != null) {
      event = event.addKeyValue("listSize", entry.listSize());
    }
    event.log("access");
  }

  /**
   * Tells if an entry can be written now. A write request must not run without its audit entry.
   *
   * @return true when the logger is on and at least one of its appenders runs
   */
  boolean canWrite() {
    if (!LOG.isInfoEnabled()) {
      return false;
    }
    if (!(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
      return true;
    }
    Logger logger = context.getLogger(LOGGER);
    while (logger != null) {
      Iterator<Appender<ILoggingEvent>> appenders = logger.iteratorForAppenders();
      while (appenders.hasNext()) {
        if (appenders.next().isStarted()) {
          return true;
        }
      }
      if (!logger.isAdditive()) {
        return false;
      }
      logger = parent(context, logger);
    }
    return false;
  }

  private static Logger parent(LoggerContext context, Logger logger) {
    String name = logger.getName();
    if (org.slf4j.Logger.ROOT_LOGGER_NAME.equals(name)) {
      return null;
    }
    int dot = name.lastIndexOf('.');
    return dot < 0
        ? context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
        : context.getLogger(name.substring(0, dot));
  }
}
