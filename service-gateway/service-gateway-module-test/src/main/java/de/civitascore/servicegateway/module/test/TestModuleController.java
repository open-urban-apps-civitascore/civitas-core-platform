package de.civitascore.servicegateway.module.test;

import de.civitascore.servicegateway.api.OpaListQuery;
import de.civitascore.servicegateway.api.PageLimits;
import de.civitascore.servicegateway.api.RequestContext;
import de.civitascore.servicegateway.api.SecureXml;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.w3c.dom.Document;

/** Controller of the test module. */
@RestController
class TestModuleController {

  private static final List<String> ITEMS = List.of("A", "B", "C");

  private final RequestContext context;
  private final OpaListQuery opa;
  private final PageLimits pageLimits;
  private final TestModuleCalls calls;

  TestModuleController(
      RequestContext context, OpaListQuery opa, PageLimits pageLimits, TestModuleCalls calls) {
    this.context = context;
    this.opa = opa;
    this.pageLimits = pageLimits;
    this.calls = calls;
  }

  @GetMapping("/v1/test/caller")
  Map<String, String> caller() {
    calls.called();
    return Map.of("caller", context.caller().id());
  }

  /**
   * The list from OPA is applied outside the filter of the caller, so the filter cannot widen it.
   */
  @GetMapping("/v1/test/items")
  Map<String, Object> items(
      @RequestParam(required = false) String filter,
      @RequestParam(required = false) Integer pageSize) {
    calls.called();
    Set<String> readable = Set.copyOf(opa.queryStrings("readable_items"));
    List<String> result =
        ITEMS.stream()
            .filter(readable::contains)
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

  @GetMapping("/v1/test/public")
  Map<String, String> publicRoute() {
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
}
