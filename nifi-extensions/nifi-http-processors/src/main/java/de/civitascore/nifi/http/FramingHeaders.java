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

  private FramingHeaders() {}

  /** Adds a violation for each header of an API call with a body that sets the framing. */
  static void addViolations(List<Parameter> headers, List<String> violations) {
    for (int index = 0; index < headers.size(); index++) {
      if (NAMES.contains(headers.get(index).name().toLowerCase(Locale.ROOT))) {
        violations.add("headers[" + index + "].name names a header that a body does not allow");
      }
    }
  }
}
