package de.civitascore.portal.model.saga;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * A named API carried in the {@code namedApis} list of the dataset saga trigger payload. The
 * config-adapter reads these entries into its {@code NamedApi} record and creates one APISIX route
 * for each entry.
 *
 * <p>This type lives in portal-model, like {@link LayerPayload}, so that portal-backend can send
 * fields that the released config-adapter API does not have yet. The JSON shape is the contract.
 *
 * <p>{@code @JsonInclude(NON_NULL)} is necessary on this nested record: the annotation on the outer
 * trigger records filters only the top-level fields. The config-adapter rejects literal {@code
 * null} values.
 *
 * <ul>
 *   <li>{@code slug} — required; the URL segment of the public route.
 *   <li>{@code standard} — required; the API standard, e.g. {@code NGSI_LD}.
 *   <li>{@code version}, {@code name}, {@code description} — optional.
 *   <li>{@code subscriptionsEnabled} — "Enable subscriptions" (AC-55, AC-56). Always sent. It is
 *       {@code true} only for an NGSI_LD API. A consumer that does not find the field uses {@code
 *       false}.
 *   <li>{@code writesEnabled} — "Enable data writes" (AC-50, AC-51). Always sent. It is {@code
 *       true} only for an NGSI_LD API. A consumer that does not find the field uses {@code false}.
 *   <li>{@code notificationAllowlist} — the allowlist of notification targets of the API (AC-49,
 *       R-49). Always sent, an empty list when the API has no entries. Only an NGSI_LD API has
 *       entries. A consumer that does not find the field uses an empty list.
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NamedApiPayload(
    String slug,
    String standard,
    String version,
    String name,
    String description,
    boolean subscriptionsEnabled,
    boolean writesEnabled,
    List<String> notificationAllowlist) {

  /** An absent allowlist is an empty allowlist, so that the field is always sent. */
  public NamedApiPayload {
    notificationAllowlist =
        notificationAllowlist == null ? List.of() : List.copyOf(notificationAllowlist);
  }
}
