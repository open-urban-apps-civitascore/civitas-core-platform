/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import java.util.List;
import java.util.Optional;

/**
 * Whether the allowlist of a named API allows a notification target, with the rules of the gateway
 * plugin (E5): scheme, host, port and path prefix. A {@code *} in the host of an entry matches one
 * or more whole labels. The host is not resolved. The shared test vectors {@code
 * apisix-plugins/ngsi-ld-guard/t/target-cases.json} keep this class and the plugin equal.
 */
final class NotificationTargets {

  private static final String WILDCARD = "*";
  private static final String ROOT = "/";

  private NotificationTargets() {}

  /** Whether an entry of the allowlist allows the target. A target of a wrong form is not. */
  static boolean allowed(String target, List<String> allowlist) {
    if (target == null || target.indexOf('#') >= 0) {
      return false;
    }
    Optional<NotificationUrl> url =
        NotificationUrl.parse(target, false).filter(parsed -> !parsed.hasTraversal());
    return url.isPresent()
        && allowlist.stream()
            .map(NotificationTargets::parseEntry)
            .flatMap(Optional::stream)
            .anyMatch(entry -> matches(url.get(), entry));
  }

  /** An allowlist entry; an entry that does not parse matches nothing. */
  private static Optional<NotificationUrl> parseEntry(String entry) {
    return NotificationUrl.parse(entry, true)
        .filter(url -> !url.hasTraversal())
        .filter(
            url ->
                url.labels().stream()
                    .noneMatch(
                        label ->
                            label.isEmpty()
                                || !WILDCARD.equals(label) && label.contains(WILDCARD)));
  }

  private static boolean matches(NotificationUrl target, NotificationUrl entry) {
    boolean schemeOk =
        target.scheme().equals(entry.scheme())
            || "https".equals(target.scheme()) && "http".equals(entry.scheme());
    boolean portOk =
        entry.port() != null ? target.effectivePort() == entry.port() : target.defaultPort();
    return schemeOk
        && portOk
        && labelsMatch(target.labels(), 0, entry.labels(), 0)
        && pathMatches(target.path(), entry.path());
  }

  /** Whether the target labels from {@code ti} match the entry labels from {@code pi}. */
  private static boolean labelsMatch(List<String> target, int ti, List<String> entry, int pi) {
    if (pi >= entry.size()) {
      return ti >= target.size();
    }
    if (WILDCARD.equals(entry.get(pi))) {
      for (int k = ti; k < target.size(); k++) {
        if (target.get(k).isEmpty()) {
          return false;
        }
        if (labelsMatch(target, k + 1, entry, pi + 1)) {
          return true;
        }
      }
      return false;
    }
    return ti < target.size()
        && target.get(ti).equals(entry.get(pi))
        && labelsMatch(target, ti + 1, entry, pi + 1);
  }

  /** Below the entry path when it ends with '/', else the same path or below it. */
  private static boolean pathMatches(String path, String entryPath) {
    if (ROOT.equals(entryPath)) {
      return true;
    }
    return entryPath.endsWith(ROOT)
        ? path.startsWith(entryPath)
        : path.equals(entryPath) || path.startsWith(entryPath + ROOT);
  }
}
