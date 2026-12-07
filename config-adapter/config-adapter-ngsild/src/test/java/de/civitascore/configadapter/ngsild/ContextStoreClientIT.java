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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.testsupport.TestContainerImages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * {@link ContextStoreClient} against the context backend in NGINX (design 11.11, test row "C12
 * write listener"; D15 image). The container uses the configuration of the dev environment ({@code
 * dev-environment/ngsi-ld/context-backend/nginx.conf} and its dev-only {@code htpasswd}), the
 * template of the Helm chart, so that this test and the dev environment cannot drift apart.
 *
 * <p>Not covered here: the NetworkPolicy of the write listener (civitas-core-deployment).
 */
@Testcontainers
class ContextStoreClientIT {

  private static final int READ_PORT = 8080;
  private static final int WRITE_PORT = 8081;

  /** DEV ONLY credentials of {@code dev-environment/ngsi-ld/context-backend/htpasswd}. */
  private static final String USER = "config-adapter-ngsild";

  private static final String PASSWORD = "dev-only-context-store-password";

  private static final String DS = NgsiLdSagaHandlerTest.DS;
  private static final String OTHER = NgsiLdSagaHandlerTest.OTHER;
  private static final NgsiLdContextId WEATHER =
      new NgsiLdContextId(NgsiLdSagaHandlerTest.ELEMENT, "WeatherObserved");
  private static final NgsiLdContextId DEVICE =
      new NgsiLdContextId(NgsiLdSagaHandlerTest.ELEMENT, "Device");
  private static final Map<String, Object> DOCUMENT =
      Map.of("@context", Map.of("temperature", "https://example.org/temperature"));

  @Container
  @SuppressWarnings("resource")
  private static final GenericContainer<?> NGINX =
      new GenericContainer<>(DockerImageName.parse(TestContainerImages.NGINX_UNPRIVILEGED))
          .withCopyFileToContainer(
              MountableFile.forHostPath(contextBackend("nginx.conf"), 0644),
              "/etc/nginx/nginx.conf")
          .withCopyFileToContainer(
              MountableFile.forHostPath(contextBackend("htpasswd"), 0644),
              "/etc/nginx/auth/htpasswd")
          // As in Helm: the documents and the temporary files on writable volumes, owner nginx.
          .withTmpFs(Map.of("/data", "rw,uid=101,gid=101,mode=0755", "/tmp", "rw"))
          .withExposedPorts(READ_PORT, WRITE_PORT)
          .waitingFor(
              Wait.forHttp("/")
                  .forPort(READ_PORT)
                  .forStatusCode(404)
                  .withStartupTimeout(Duration.ofMinutes(1)));

  private final OkHttpClient http = new OkHttpClient();

  /**
   * The dev-environment configuration, found from the working directory of the build, like {@code
   * TrustedHeaderGatewayContractTest} of portal-backend.
   */
  private static Path contextBackend(String file) {
    Path dir = Path.of("").toAbsolutePath();
    for (int i = 0; i < 6 && dir != null; i++) {
      Path candidate = dir.resolve("dev-environment/ngsi-ld/context-backend").resolve(file);
      if (Files.isRegularFile(candidate)) {
        return candidate;
      }
      dir = dir.getParent();
    }
    throw new IllegalStateException(
        "Could not locate dev-environment/ngsi-ld/context-backend/"
            + file
            + " from "
            + Path.of("").toAbsolutePath());
  }

  private static String url(int port) {
    return "http://" + NGINX.getHost() + ":" + NGINX.getMappedPort(port);
  }

  private ContextStoreClient client(String password) {
    return new ContextStoreClient(
        () -> http, new NgsiLdSettings.ContextStore(url(WRITE_PORT), USER, password));
  }

  private ContextStoreClient client() {
    return client(PASSWORD);
  }

  @AfterEach
  void cleanUp() {
    client().deleteFolder(DS);
    client().deleteFolder(OTHER);
  }

  @Test
  void put_withCredentials_writesTheDocumentThatTheReadListenerServes() throws IOException {
    client().put(DS, WEATHER, DOCUMENT);

    Request read =
        new Request.Builder().url(url(READ_PORT) + "/" + DS + "/" + WEATHER.value()).build();
    try (Response response = http.newCall(read).execute()) {
      assertEquals(200, response.code());
      assertEquals("application/ld+json", response.header("Content-Type"));
      assertEquals(
          "{\"@context\":{\"temperature\":\"https://example.org/temperature\"}}",
          response.body().string());
    }
  }

  /** D17: the listing of the real NGINX carries an RFC 1123 {@code mtime} that the client reads. */
  @Test
  void folders_listsTheDatasetFoldersWithTheirModificationTime() {
    Instant before = Instant.now().minusSeconds(60);
    client().put(DS, WEATHER, DOCUMENT);
    client().put(OTHER, DEVICE, DOCUMENT);

    List<ContextStoreClient.Folder> folders = client().folders();

    assertEquals(
        List.of(DS, OTHER),
        folders.stream().map(ContextStoreClient.Folder::name).sorted().toList());
    for (ContextStoreClient.Folder folder : folders) {
      Optional<Instant> modified = folder.modified();
      assertTrue(modified.isPresent(), folder.name());
      assertTrue(modified.get().isAfter(before), folder + " is new");
      assertTrue(modified.get().isBefore(Instant.now().plusSeconds(60)), folder + " is new");
    }
  }

  @Test
  void deleteFolder_withDepthInfinity_deletesTheFolderWithAllDocuments() throws IOException {
    ContextStoreClient client = client();
    client.put(DS, WEATHER, DOCUMENT);
    client.put(DS, DEVICE, DOCUMENT);
    client.put(OTHER, DEVICE, DOCUMENT);

    assertTrue(client.deleteFolder(DS));

    assertEquals(
        List.of(OTHER), client.folders().stream().map(ContextStoreClient.Folder::name).toList());
    Request read =
        new Request.Builder().url(url(READ_PORT) + "/" + DS + "/" + WEATHER.value()).build();
    try (Response response = http.newCall(read).execute()) {
      assertEquals(404, response.code());
    }
    assertFalse(client.deleteFolder(DS), "a missing folder is no error");
  }

  @Test
  void anyCall_withWrongCredentials_isRejectedWith401() {
    ContextStoreClient client = client("wrong-password");

    for (SagaApiException e :
        List.of(
            assertThrows(SagaApiException.class, client::folders),
            assertThrows(SagaApiException.class, () -> client.put(DS, WEATHER, DOCUMENT)),
            assertThrows(SagaApiException.class, () -> client.deleteFolder(DS)))) {
      assertEquals(401, e.statusCode());
      assertFalse(e.getMessage().contains("wrong-password"), e.getMessage());
    }
    assertTrue(client().folders().isEmpty(), "nothing written");
  }

  @Test
  void anyCall_withoutCredentials_isRejectedWith401() throws IOException {
    String folder = url(WRITE_PORT) + "/" + DS + "/";
    List<Request> requests =
        List.of(
            new Request.Builder().url(url(WRITE_PORT) + "/").get().build(),
            new Request.Builder()
                .url(folder + WEATHER.value())
                .put(RequestBody.create("{}", ContextStoreClient.JSON_LD))
                .build(),
            new Request.Builder().url(folder).header("Depth", "infinity").delete().build());
    for (Request request : requests) {
      try (Response response = http.newCall(request).execute()) {
        assertEquals(401, response.code(), request.method());
      }
    }
    assertTrue(client().folders().isEmpty(), "nothing written");
  }
}
