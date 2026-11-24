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

import java.util.Arrays;
import java.util.Optional;
import org.apache.nifi.web.client.api.HttpRequestMethod;
import org.apache.nifi.web.client.api.StandardHttpRequestMethod;

/** The HTTP methods an API call may use, and whether their request may carry a body. */
enum HttpMethod {
  GET(StandardHttpRequestMethod.GET, false),
  POST(StandardHttpRequestMethod.POST, true),
  PATCH(StandardHttpRequestMethod.PATCH, true),
  PUT(StandardHttpRequestMethod.PUT, true),
  DELETE(StandardHttpRequestMethod.DELETE, false);

  private final HttpRequestMethod requestMethod;
  private final boolean allowsBody;

  HttpMethod(HttpRequestMethod requestMethod, boolean allowsBody) {
    this.requestMethod = requestMethod;
    this.allowsBody = allowsBody;
  }

  /** The method with exactly this name, or empty. */
  static Optional<HttpMethod> named(String name) {
    return Arrays.stream(values()).filter(method -> method.name().equals(name)).findFirst();
  }

  HttpRequestMethod requestMethod() {
    return requestMethod;
  }

  boolean allowsBody() {
    return allowsBody;
  }
}
