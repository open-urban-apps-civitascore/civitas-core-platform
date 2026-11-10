package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.Caller;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Applies the access mode to the caller header, including requests rejected before authentication.
 */
final class CallerResolver {
  private final CallerParser parser;

  CallerResolver(CallerParser parser) {
    this.parser = parser;
  }

  /** A missing optional header is anonymous; an invalid required or optional header gives null. */
  Caller resolve(HttpServletRequest request, AccessMode mode) {
    String userinfo = request.getHeader(CallerParser.HEADER);
    if (mode == AccessMode.AUTHENTICATED || (mode == AccessMode.OPTIONAL && userinfo != null)) {
      return parser.parse(userinfo);
    }
    return Caller.anonymous();
  }

  /** Early rejections use a valid header if available. Public routes always stay anonymous. */
  Caller forLog(HttpServletRequest request, AccessMode mode) {
    if (mode == AccessMode.PUBLIC) {
      return Caller.anonymous();
    }
    Caller caller = parser.parse(request.getHeader(CallerParser.HEADER));
    return caller == null ? Caller.anonymous() : caller;
  }
}
