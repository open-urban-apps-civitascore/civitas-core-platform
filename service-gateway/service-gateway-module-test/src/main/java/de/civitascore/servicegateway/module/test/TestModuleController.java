package de.civitascore.servicegateway.module.test;

import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.PageLimits;
import de.civitascore.servicegateway.api.RequestContext;
import de.civitascore.servicegateway.api.SecureXml;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.w3c.dom.Document;

/** Controller of the test module. */
@RestController
class TestModuleController {

  /** The entries of the test module, each in its own scope; "B" is also in a Data pool. */
  private static final List<TestItem> ITEMS =
      List.of(
          new TestItem("A", TestItem.SCOPE_A, null),
          new TestItem("B", TestItem.SCOPE_B, TestItem.POOL_B),
          new TestItem("C", TestItem.SCOPE_C, null));

  private final RequestContext context;
  private final AllowedScopes scopes;
  private final PageLimits pageLimits;
  private final TestModuleCalls calls;

  private final TestModuleSettings settings;

  TestModuleController(
      RequestContext context,
      AllowedScopes scopes,
      PageLimits pageLimits,
      TestModuleCalls calls,
      TestModuleSettings settings) {
    this.context = context;
    this.scopes = scopes;
    this.pageLimits = pageLimits;
    this.calls = calls;
    this.settings = settings;
  }

  /** Access mode optional: the caller or anonymous; the allowed scopes filter for both. */
  @GetMapping("/v1/test/optional/items")
  Map<String, Object> optionalItems() {
    calls.called();
    return Map.of("caller", context.caller().id(), "items", visible());
  }

  /** A POST that only reads, for example a search with a body. */
  @PostMapping("/v1/test/search")
  Map<String, Object> search(@RequestBody byte[] body) {
    calls.called();
    return Map.of("items", visible());
  }

  /** Public, but only with the parameter "format": a mapping condition (C7-1). */
  @GetMapping(path = "/v1/test/cond/open", params = "format")
  Map<String, String> conditionalOpen() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  /** Needs a caller. Spring MVC falls back to it when the condition above does not match. */
  @GetMapping("/v1/test/cond/{id}")
  Map<String, String> conditionalItem() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  @GetMapping("/v1/test/settings")
  Map<String, String> settings() {
    calls.called();
    return Map.of("greeting", String.valueOf(settings.greeting()));
  }

  /** Errors of this route use the renderer of the test module; the list query can give 503. */
  @GetMapping("/v1/test/rendered")
  Map<String, Object> rendered() {
    calls.called();
    return Map.of("items", visible());
  }

  @GetMapping("/v1/test/rendered-error")
  Map<String, String> renderedError() {
    calls.called();
    return Map.of("ok", "true");
  }

  /** A renderer with an invalid content type. */
  @GetMapping("/v1/test/rendered-badtype")
  Map<String, Object> renderedBadType() {
    calls.called();
    return Map.of("items", visible());
  }

  /** A renderer with a wildcard content type. */
  @GetMapping("/v1/test/rendered-wildcard")
  Map<String, Object> renderedWildcard() {
    calls.called();
    return Map.of("items", visible());
  }

  @GetMapping("/v1/test/rendered-broken")
  Map<String, String> renderedBroken() {
    calls.called();
    return Map.of("ok", "true");
  }

  @GetMapping("/v1/test/caller")
  Map<String, String> caller() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  /**
   * The allowed scopes are applied outside the filter of the caller, so the filter cannot widen it.
   */
  @GetMapping("/v1/test/items")
  Map<String, Object> items(
      @RequestParam(required = false) String filter,
      @RequestParam(required = false) Integer pageSize) {
    calls.called();
    AllowedScopes.Scopes allowed = scopes.get();
    List<String> result =
        ITEMS.stream()
            .filter(item -> allowed.allows(item.scope(), item.pool()))
            .map(TestItem::name)
            .filter(item -> filter == null || item.equals(filter))
            .limit(pageLimits.pageSize(pageSize))
            .toList();
    return Map.of("items", result);
  }

  @PostMapping("/v1/test/items/new")
  Map<String, Integer> create(@RequestBody byte[] body) {
    calls.called();
    return Map.of("received", body.length);
  }

  @PostMapping("/v1/test/form")
  Map<String, String> form(@RequestParam String name) {
    calls.called();
    return Map.of("name", name);
  }

  @PostMapping("/v1/test/public/new")
  Map<String, Integer> publicCreate(@RequestBody byte[] body) {
    calls.called();
    return Map.of("received", body.length);
  }

  @PutMapping("/v1/test/form-put")
  Map<String, String> formPut(@RequestParam String name) {
    calls.called();
    return Map.of("name", name);
  }

  @GetMapping("/v1/test/mdc")
  Map<String, String> mdc() {
    calls.called();
    // A module that uses MDC keys with the names of access log fields.
    MDC.put("route", "module-value");
    MDC.put("caller", "module-value");
    return Map.of("mdc", "set");
  }

  @PostMapping("/v1/test/fail")
  Map<String, String> fail() {
    calls.called();
    throw new AssertionError("module code failed");
  }

  @GetMapping("/v1/test/public")
  Map<String, String> openRoute() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  @GetMapping("/v1/test/undeclared")
  Map<String, String> undeclared() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  @GetMapping("/v1/test/cors")
  Map<String, String> cors() {
    calls.called();
    return Map.of("cors", "ok");
  }

  @PostMapping("/v1/test/xml")
  Map<String, String> xml(@RequestBody byte[] body) {
    calls.called();
    Document document = SecureXml.parse(new ByteArrayInputStream(body));
    return Map.of("root", document.getDocumentElement().getLocalName());
  }

  /** The names of the entries that the allowed scopes show. */
  private List<String> visible() {
    AllowedScopes.Scopes allowed = scopes.get();
    return ITEMS.stream()
        .filter(item -> allowed.allows(item.scope(), item.pool()))
        .map(TestItem::name)
        .toList();
  }
}
