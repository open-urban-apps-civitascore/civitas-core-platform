package de.civitascore.portal.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Ties the body fields the backend verifies to the gateway plugin and to the OPA rules. A pointer
 * the gateway does not copy reaches neither OPA nor the backend, and every request that needs it is
 * denied.
 */
@DisplayName("Request facts contract (gateway plugin, OPA rules)")
class RequestFactsContractTest {

  private static final String PLUGIN =
      "dev-environment/apisix/apisix_conf/custom_plugins/apisix/plugins/civitas-request-facts.lua";
  private static final Pattern FIELDS = Pattern.compile("local FIELDS = \\{([^}]*)}");
  private static final Pattern LUA_STRING = Pattern.compile("\"(/[^\"]+)\"");

  @Test
  @DisplayName("the plugin copies exactly the verified pointers")
  void pluginListsEveryPointer() throws IOException {
    Matcher fields = FIELDS.matcher(Files.readString(repoFile(PLUGIN)));
    assertThat(fields.find()).as("FIELDS in %s", PLUGIN).isTrue();

    List<String> pointers = new ArrayList<>();
    Matcher item = LUA_STRING.matcher(fields.group(1));
    while (item.find()) {
      pointers.add(item.group(1));
    }

    assertThat(pointers).containsExactlyElementsOf(RequestFactPointers.ALL);
  }

  @Test
  @DisplayName("the dev gateway configs enable the plugin without options")
  void devGatewayConfigsEnableThePlugin() throws IOException {
    assertThat(Files.readString(repoFile("dev-environment/apisix/apisix_conf/apisix.yaml")))
        .contains("civitas-request-facts: {}");
    assertThat(Files.readString(repoFile("dev-environment/apisix/seed-routes.sh")))
        .contains("\\\"civitas-request-facts\\\": {}");
  }

  @Test
  @DisplayName("every verified pointer has an OPA rule that reads it")
  void opaRulesReadEveryPointer() throws IOException {
    String rules = Files.readString(repoFile("authz/rego/policy/facts_rules.rego"));

    for (String pointer : RequestFactPointers.ALL) {
      assertThat(rules).as("facts_rules.rego reads %s", pointer).contains("\"" + pointer + "\"");
    }
  }

  private static Path repoFile(String relative) {
    Path dir = Path.of("").toAbsolutePath();
    for (int i = 0; i < 8 && dir != null; i++) {
      Path candidate = dir.resolve(relative);
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
      dir = dir.getParent();
    }
    throw new IllegalStateException(relative + " not found above " + Path.of("").toAbsolutePath());
  }
}
