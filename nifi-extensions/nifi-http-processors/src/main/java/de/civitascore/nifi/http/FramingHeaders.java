/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.http;

import de.civitascore.nifi.http.ApiCall.Parameter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The headers that set the message framing, which an API call with a body must not send. Next to a
 * body and the client's Content-Length, a user-set Transfer-Encoding would let the body hold a
 * second request. Without a body they stay allowed, so that API calls saved before the body existed
 * keep working.
 */
final class FramingHeaders {

  private static final Set<String> NAMES =
      Set.of("keep-alive", "proxy-connection", "te", "trailer", "transfer-encoding");
  private static final String VIOLATION = "names a header that a body does not allow";

  private FramingHeaders() {}

  /**
   * Adds a violation for each header of an API call with a body that sets the framing, the cursor
   * header included.
   */
  static void addViolations(
      List<Parameter> headers, Optional<Pagination> pagination, List<String> violations) {
    for (int index = 0; index < headers.size(); index++) {
      if (isFraming(headers.get(index).name())) {
        violations.add("headers[" + index + "].name " + VIOLATION);
      }
    }
    if (pagination.orElse(null) instanceof CursorPagination cursor
        && cursor.cursorIn() == ParameterLocation.HEADER
        && isFraming(cursor.cursorParameter())) {
      violations.add("pagination.cursorParameter " + VIOLATION);
    }
  }

  /** A missing name has its own violation already. */
  private static boolean isFraming(String name) {
    return name != null && NAMES.contains(name.toLowerCase(Locale.ROOT));
  }
}
