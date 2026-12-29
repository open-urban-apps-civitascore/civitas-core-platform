package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.GatewayRequestFactsConfiguration;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.UseCase;
import de.civitascore.portal.model.input.PackageManifestInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.UseCaseRepository;
import de.civitascore.portal.security.AllowedScopesFilter;
import de.civitascore.portal.security.RequestFactPointers;
import de.civitascore.portal.security.RequestFactsVerifier;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for {@link UseCaseController}: the install and the uninstall of a package
 * through the API, with the database, the registry and the record of the install.
 */
@DisplayName("Use cases")
class UseCaseControllerIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String PACKAGE_ID = "tree-cadastre";
  private static final String SCHEMA = "https://json-schema.org/draft/2020-12/schema";
  private static final String DATASOURCE_SCHEMA =
      "https://civitasconnect.digital/core/datasource/v1";

  /** The UUID of a Data structure on another instance. */
  private static final String FOREIGN_UUID = "0b9e5b0e-6a3f-4c1e-9d2a-7f3c2e1a5b4d";

  /** A Data structure URN of another instance, as a package from that instance carries it. */
  private static final String FOREIGN_URN =
      "urn:core:platform:civitas:datastructure:common:" + FOREIGN_UUID;

  /** The UUID of an Element on another instance. */
  private static final String FOREIGN_ELEMENT_UUID = "5d1c7a2e-3b4f-4a6d-8e9f-0a1b2c3d4e5f";

  /** Identities as the package gives them. They are not CORE URNs of an instance. */
  private static final String SOURCE_URN =
      "urn:core:standard:test:datasource:environment:treedb:al7cx8sr5i";

  private static final String FEED_URN =
      "urn:core:standard:test:datasource:environment:airfeed:i9071kflgc";
  private static final String DATASET_URN =
      "urn:core:standard:test:dataset:environment:trees:q1w2e3r4t5";
  private static final String API_URN = "urn:core:standard:test:api:environment:map:y6u7i8o9p0";

  /** The members of a tree map package, as the package gives them. */
  private static final String ROW_URN =
      "urn:core:standard:test:datastructure:environment:cadastrerow:ny4qd9zowt";

  private static final String STREET_TREE_URN =
      "urn:core:standard:test:datastructure:environment:streettree:f1i2sjhgvq";
  private static final String CADASTRE_URN =
      "urn:core:standard:test:datasource:environment:cadastredb:b7cx8sr5i1";
  private static final String CADASTRE_MAPPING_URN =
      "urn:core:standard:test:mapping:environment:cadastretotree:jd1uf7qtd1";
  private static final String TREE_TABLE_ID = "street-trees";
  private static final String TREE_TABLE_URN =
      "urn:core:standard:test:datasink:environment:treetable:x9dj5i0jl2";
  private static final String CADASTRE_IMPORT_URN =
      "urn:core:standard:test:pipeline:environment:cadastreimport:c2d3e4f5g6";
  private static final String GREEN_URN =
      "urn:core:standard:test:style:environment:treesgreen:h7i8j9k0l1";
  private static final String ORANGE_URN =
      "urn:core:standard:test:style:environment:treesorange:m2n3o4p5q6";
  private static final String TREES_LAYER_URN =
      "urn:core:standard:test:layer:environment:streettrees:r7s8t9u0v1";

  /** The members of an air quality package, as the package gives them. */
  private static final String MEASUREMENT_URN =
      "urn:core:standard:test:datastructure:environment:airmeasurement:8vuby3re7d";

  private static final String STATION_URN =
      "urn:core:standard:test:datastructure:environment:airstation:v6lve8eqmu";
  private static final String AIR_FEED_URN =
      "urn:core:standard:test:datasource:environment:airmeasurementfeed:w2x3y4z5a6";

  /** The kinds whose members belong to a Dataset and name it in {@code dataSetRef}. */
  private static final Set<String> PART_OF_DATASET =
      Set.of("api", "mapping", "datasink", "pipeline", "style", "layer");

  private static final String PARKS_DATASET_URN =
      "urn:core:standard:test:dataset:environment:parks:h8j9k0l1m2";
  private static final String PARKS_API_URN =
      "urn:core:standard:test:api:environment:parks:n3o4p5q6r7";
  private static final String AIR_DATASET_URN =
      "urn:core:standard:test:dataset:environment:airquality:b7c8d9e0f1";
  private static final String AIR_MAPPING_URN =
      "urn:core:standard:test:mapping:environment:measurementtostation:qguc1fua9r";
  private static final String SENSOR_STORE_URN =
      "urn:core:standard:test:datasink:environment:sensorstore:s53sq3rtwj";
  private static final String AIR_IMPORT_URN =
      "urn:core:standard:test:pipeline:environment:airimport:g2h3i4j5k6";

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private UseCaseRepository useCaseRepository;
  @Autowired private DataStructureRepository dataStructureRepository;
  @Autowired private DataSourceRepository dataSourceRepository;
  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private ModelRegistryGateway registry;
  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void cleanup() {
    useCaseRepository.deleteAll();
    portalData.cleanAll();
  }

  @Test
  @DisplayName("POST installs the Data structure under a URN of this instance and keeps it DRAFT")
  void install_whenPackageHasOneDataStructure_returnsTheRecord() {
    ResponseEntity<String> installed =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    JsonNode body = json(installed.getBody());
    assertThat(body.get("packageId").asString()).isEqualTo(PACKAGE_ID);
    JsonNode line = onlyLine(body);
    UUID shellId = UUID.fromString(line.get("shellId").asString());
    assertThat(line.get("artifactType").asString()).isEqualTo("DATA_STRUCTURE");
    assertThat(line.get("origin").asString()).isEqualTo(FOREIGN_URN);
    assertThat(line.get("urn").asString())
        .contains(shellId.toString())
        .doesNotContain(FOREIGN_UUID);
    assertThat(line.get("versionedUrn").asString()).startsWith(line.get("urn").asString());
    JsonNode structure = json(get("/datastructures/" + shellId).getBody());
    assertThat(
            structure
                .get("dataStructureVersions")
                .get(0)
                .get("dataStructureVersionStatus")
                .asString())
        .isEqualTo("DRAFT");
    assertThat(get("/use-cases/" + body.get("id").asString()).getStatusCode())
        .isEqualTo(HttpStatus.OK);
  }

  @Test
  @DisplayName("POST keeps the references between the members of a Data structure")
  void install_whenMembersReferenceEachOther_storesTheReferencesToTheCopies() {
    ResponseEntity<String> installed =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    JsonNode line = onlyLine(json(installed.getBody()));

    Map<String, Object> root =
        shapeOf(registry.fetchStoredModel(line.get("urn").asString()).orElseThrow().content());
    String treeReference = referenceOf(root, "tree");
    Map<String, Object> tree =
        registry.fetchStoredModel(registry.logicalUrn(treeReference)).orElseThrow().content();
    String locationReference = referenceOf(tree, "location");

    assertThat(treeReference).startsWith("urn:core:").doesNotContain(FOREIGN_ELEMENT_UUID);
    assertThat(locationReference).startsWith("urn:core:");
    assertThat(registry.fetchStoredModel(registry.logicalUrn(locationReference))).isPresent();
  }

  @Test
  @DisplayName("POST installs a $defs library and keeps its description on the Data structure")
  void install_whenLibraryHasADescription_storesItOnTheDataStructure() {
    ResponseEntity<String> installed =
        post(
            request(
                PACKAGE_ID,
                member("datastructure", FOREIGN_URN, "Tree cadastre", null, treeLibrary())));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    JsonNode line = onlyLine(json(installed.getBody()));
    JsonNode structure = json(get("/datastructures/" + line.get("shellId").asString()).getBody());
    assertThat(structure.get("description").asString()).isEqualTo("The trees of the city");
    Map<String, Object> stored =
        registry.fetchStoredModel(line.get("urn").asString()).orElseThrow().content();
    assertThat(stored).doesNotContainKey("description");
    assertThat(shapeOf(stored)).containsKey("properties");
  }

  @Test
  @DisplayName("POST refuses a second install of the same package")
  void install_whenPackageIsInstalled_returnsConflict() {
    assertThat(post(request(PACKAGE_ID, member("Tree cadastre", treeModel()))).getStatusCode())
        .isEqualTo(HttpStatus.CREATED);
    long structures = dataStructureRepository.count();

    ResponseEntity<String> again = post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));

    assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(json(again.getBody()).get("status").asInt()).isEqualTo(409);
    assertThat(useCaseRepository.count()).isEqualTo(1);
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST installs the same package in two Data pools and records the Data pool of each")
  void install_whenPackageIsInstalledInAnotherDatapool_installsItAgain() {
    DataPool first = portalData.dataPool();
    DataPool second = portalData.dataPool();

    ResponseEntity<String> inFirst =
        post(request(first.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));
    ResponseEntity<String> inSecond =
        post(
            request(second.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));

    assertThat(inFirst.getStatusCode()).as("%s", inFirst.getBody()).isEqualTo(HttpStatus.CREATED);
    assertThat(inSecond.getStatusCode()).as("%s", inSecond.getBody()).isEqualTo(HttpStatus.CREATED);
    assertThat(json(inFirst.getBody()).get("datapoolId").asString())
        .isEqualTo(first.getId().toString());
    assertThat(json(inSecond.getBody()).get("datapoolId").asString())
        .isEqualTo(second.getId().toString());
    assertThat(shellIdOf(linesOf(inSecond), SOURCE_URN))
        .isNotEqualTo(shellIdOf(linesOf(inFirst), SOURCE_URN));
    assertThat(shellIdOf(linesOf(inSecond), FOREIGN_URN))
        .isNotEqualTo(shellIdOf(linesOf(inFirst), FOREIGN_URN));
  }

  @Test
  @DisplayName("POST refuses a second install of the same package in the same Data pool")
  void install_whenPackageIsInstalledInTheDatapool_returnsConflict() {
    DataPool pool = portalData.dataPool();
    ResponseEntity<String> installed =
        post(request(pool.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    long sources = dataSourceRepository.count();

    ResponseEntity<String> again =
        post(request(pool.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));

    assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(useCaseRepository.count()).isEqualTo(1);
    assertThat(dataSourceRepository.count()).isEqualTo(sources);
  }

  @Test
  @DisplayName("POST refuses a Data pool that differs from the Data pool OPA decided on")
  void install_whenRequestFactsNameAnotherDatapool_returnsForbidden() {
    DataPool pool = portalData.dataPool();
    DataPool authorized = portalData.dataPool();
    long structures = dataStructureRepository.count();
    HttpHeaders headers = authHeaders();
    headers.set(
        RequestFactsVerifier.HEADER_NAME,
        GatewayRequestFactsConfiguration.document(
            "ok", Map.of(RequestFactPointers.DATAPOOL_ID, authorized.getId().toString())));

    ResponseEntity<String> installed =
        send(
            "/use-cases",
            HttpMethod.POST,
            new HttpEntity<>(
                request(
                    pool.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()),
                headers),
            String.class);

    assertThat(installed.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST refuses a version in an API call, also when the request facts carry it")
  void install_whenAnApiCallNamesAVersionOfThisInstance_returnsBadRequestAndCreatesNothing() {
    DataPool pool = portalData.dataPool();
    String versionId =
        portalData
            .attachModel(
                portalData.dataStructureVersion(portalData.dataStructure()),
                portalData.dataStructureVersionModel("Tree"))
            .getId()
            .toString();
    long structures = dataStructureRepository.count();
    Map<String, Object> body =
        request(
            pool.getId(),
            PACKAGE_ID,
            member("Tree cadastre", treeModel()),
            httpSource(Map.of("name", "Trees", "dataStructureVersionId", versionId)));
    // The gateway copies this field of each body into the request facts. The endpoint does not have
    // the field, so without a check the version would look like one that OPA has seen.
    body.put("connector", Map.of("apiCalls", List.of(Map.of("dataStructureVersionId", versionId))));

    ResponseEntity<String> installed = post(body);

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(installed.getBody()).contains("connector.apiCalls[0].dataStructureVersionId");
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("GET returns the use cases, the newest first")
  void getAll_whenTwoPackagesAreInstalled_returnsTheNewestFirst() {
    assertThat(post(request(PACKAGE_ID, member("Tree cadastre", treeModel()))).getStatusCode())
        .isEqualTo(HttpStatus.CREATED);
    assertThat(post(request("park-register", member("Park register", parkModel()))).getStatusCode())
        .isEqualTo(HttpStatus.CREATED);

    ResponseEntity<String> page = get("/use-cases");

    assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
    JsonNode content = json(page.getBody()).get("content");
    assertThat(content.size()).isEqualTo(2);
    assertThat(content.get(0).get("packageId").asString()).isEqualTo("park-register");
    assertThat(content.get(1).get("packageId").asString()).isEqualTo(PACKAGE_ID);
    assertThat(content.get(1).get("artifacts").size()).isEqualTo(1);
  }

  @Test
  @DisplayName("POST refuses a package with a kind of member that the install does not know")
  void install_whenMemberKindIsUnknown_returnsBadRequestAndCreatesNothing() {
    long structures = dataStructureRepository.count();
    Map<String, Object> dashboard = new LinkedHashMap<>(member("Tree dashboard", treeModel()));
    dashboard.put("kind", "dashboard");

    ResponseEntity<String> refused =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel()), dashboard));

    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST refuses a package with a member that is null")
  void install_whenMemberIsNull_returnsBadRequestAndCreatesNothing() {
    long structures = dataStructureRepository.count();
    // Built by hand, because request() reads each member.
    List<Object> members = new ArrayList<>();
    members.add(member("Tree cadastre", treeModel()));
    members.add(null);

    ResponseEntity<String> refused =
        post(Map.of("package", Map.of("id", PACKAGE_ID, "version", "1.0.0", "members", members)));

    assertThat(refused.getStatusCode())
        .as("%s", refused.getBody())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST refuses a package with more members than the limit")
  void install_whenPackageHasTooManyMembers_returnsBadRequestAndCreatesNothing() {
    long structures = dataStructureRepository.count();
    // Each member has its own identity, so that only the limit can refuse the package.
    List<Map<String, Object>> members = new ArrayList<>();
    for (int index = 0; index <= PackageManifestInputDTO.MAX_MEMBERS; index++) {
      String urn = "urn:core:standard:test:datastructure:environment:tree:t%09d".formatted(index);
      members.add(
          member("datastructure", urn, "Tree " + index, "One tree", Map.of("type", "object")));
    }

    ResponseEntity<String> refused =
        post(Map.of("package", Map.of("id", PACKAGE_ID, "version", "1.0.0", "members", members)));

    assertThat(refused.getStatusCode())
        .as("%s", refused.getBody())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(refused.getBody())
        .contains("must not have more than " + PackageManifestInputDTO.MAX_MEMBERS);
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("The database refuses a second record of the same package")
  void saveAndFlush_whenPackageIdExists_throwsDataIntegrityViolation() {
    useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID));

    // Two installs that run at the same time both pass the check. Then the index decides.
    assertThatThrownBy(() -> useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("The database keeps one active record of a package in each Data pool")
  void saveAndFlush_whenPackageIsInTwoDatapools_keepsOneActiveRecordInEach() {
    // The record has no foreign key to the Data pool, so these Data pools need not exist.
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID, first));
    useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID, second));

    assertThatThrownBy(() -> useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID, first)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(useCaseRepository.count()).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "POST installs Data sources and a Dataset with a named API in the Data pool, as DRAFT")
  void install_whenPackageHasDataSourcesAndADataSet_createsThemAsDraftsInTheDatapool() {
    DataPool pool = portalData.dataPool();

    ResponseEntity<String> installed =
        post(
            request(
                pool.getId(),
                PACKAGE_ID,
                member("Tree cadastre", treeModel()),
                sqlSource(),
                mqttSource(Map.of()),
                dataSet(),
                // An OWS API needs a PostGIS Data sink, which this package does not have. The whole
                // use case below installs an OWS API with its Data sink.
                customTreeApi()));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    assertThat(lines)
        .extracting(line -> line.get("artifactType").asString())
        .containsExactly("DATA_STRUCTURE", "DATA_SOURCE", "DATA_SOURCE", "DATA_SET", "NAMED_API");
    JsonNode structure = lines.get(0);

    JsonNode source = json(get("/datasources/" + lines.get(1).get("shellId").asString()).getBody());
    assertThat(source.get("dataSourceStatus").asString()).isEqualTo("DRAFT");
    assertThat(source.at("/dataStructureVersion/dataStructureId").asString())
        .isEqualTo(structure.get("shellId").asString());
    assertThat(source.at("/dataStructureVersion/modelUrn").asString())
        .isEqualTo(structure.get("versionedUrn").asString());
    assertThat(source.at("/datapoolScope/type").asString()).isEqualTo("SPECIFIC");
    assertThat(source.at("/datapoolScope/datapoolIds/0").asString())
        .isEqualTo(pool.getId().toString());
    assertThat(source.at("/connector/connectorType").asString()).isEqualTo("SQL");
    assertThat(source.at("/connector/password").asString()).isEqualTo("********");
    assertThat(lines.get(1).get("origin").asString()).isEqualTo(SOURCE_URN);
    assertThat(lines.get(1).get("urn").asString()).startsWith("urn:core:");

    JsonNode dataSet = json(get("/datasets/" + lines.get(3).get("shellId").asString()).getBody());
    assertThat(dataSet.get("dataSetStatus").asString()).isEqualTo("DRAFT");
    assertThat(dataSet.at("/datapool/id").asString()).isEqualTo(pool.getId().toString());
    assertThat(dataSet.get("openDataAccess").asBoolean()).isFalse();
    assertThat(dataSet.at("/namedApis/0/slug").asString()).isEqualTo("map");
    assertThat(dataSet.at("/namedApis/0/standard").asString()).isEqualTo("CUSTOM");
    assertThat(lines.get(4).get("origin").asString()).isEqualTo(API_URN);
  }

  @Test
  @DisplayName("POST refuses a package with a Data source but without a Data pool")
  void install_whenDatapoolIsMissing_returnsBadRequestAndCreatesNothing() {
    long structures = dataStructureRepository.count();

    ResponseEntity<String> refused =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));

    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(refused.getBody()).contains("datapoolId");
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST refuses a connector key that the platform does not know, and names the key")
  void install_whenConnectorHasAnUnknownKey_returnsBadRequestWithTheKeyPath() {
    DataPool pool = portalData.dataPool();
    long structures = dataStructureRepository.count();

    ResponseEntity<String> refused =
        post(
            request(
                pool.getId(),
                PACKAGE_ID,
                member("Tree cadastre", treeModel()),
                mqttSource(Map.of("client_id", "air-quality"))));

    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(refused.getBody()).contains("connector.client_id");
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
  }

  @Test
  @DisplayName("POST keeps nothing of an install that fails after its first changes")
  void install_whenAMemberFailsAfterTheFirstChanges_returnsBadRequestAndKeepsNothing() {
    DataPool pool = portalData.dataPool();
    long structures = dataStructureRepository.count();
    long sources = dataSourceRepository.count();
    long dataSets = dataSetRepository.count();
    long artifacts = registryArtifacts();

    // An OWS API needs a PostGIS Data sink, which this package does not have. The install finds
    // this only after it created the Data structure, the Data source and the Dataset. If
    // PackagePreparer checks this rule before the first change, this test needs another member
    // that fails late.
    ResponseEntity<String> refused =
        post(
            request(
                pool.getId(),
                PACKAGE_ID,
                member("Tree cadastre", treeModel()),
                sqlSource(),
                dataSet(),
                treeMap()));

    assertThat(refused.getStatusCode())
        .as("%s", refused.getBody())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(refused.getBody()).contains("OWS");
    assertThat(useCaseRepository.count()).isZero();
    assertThat(dataStructureRepository.count()).isEqualTo(structures);
    assertThat(dataSourceRepository.count()).isEqualTo(sources);
    assertThat(dataSetRepository.count()).isEqualTo(dataSets);
    assertThat(registryArtifacts()).isEqualTo(artifacts);

    ResponseEntity<String> corrected =
        post(
            request(
                pool.getId(),
                PACKAGE_ID,
                member("Tree cadastre", treeModel()),
                sqlSource(),
                dataSet(),
                customTreeApi()));

    assertThat(corrected.getStatusCode())
        .as("%s", corrected.getBody())
        .isEqualTo(HttpStatus.CREATED);
  }

  @Test
  @DisplayName("POST installs a whole use case with its data flow and its map, as DRAFT")
  void install_whenPackageIsAWholeUseCase_bindsEachReferenceToTheCopies() {
    DataPool pool = portalData.dataPool();

    ResponseEntity<String> installed = post(treeMapRequest(pool.getId()));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    assertThat(lines)
        .extracting(line -> line.get("artifactType").asString())
        .containsExactly(
            "DATA_STRUCTURE",
            "DATA_STRUCTURE",
            "DATA_SOURCE",
            "DATA_SET",
            "MAPPING",
            "DATA_SINK",
            "DATA_SINK_TABLE",
            "NAMED_API",
            "PIPELINE",
            "STYLE",
            "STYLE",
            "LAYER");

    Map<String, Object> mapping = storedContent(lineFor(lines, CADASTRE_MAPPING_URN));
    assertThat(mapping)
        .containsEntry("source", lineFor(lines, ROW_URN).get("versionedUrn").asString())
        .containsEntry("target", lineFor(lines, STREET_TREE_URN).get("versionedUrn").asString());
    Map<String, Object> pipeline = storedContent(lineFor(lines, CADASTRE_IMPORT_URN));
    assertThat(nodeOfKind(pipeline, "source"))
        .containsEntry("sourceRef", lineFor(lines, CADASTRE_URN).get("urn").asString() + ":latest");
    assertThat(nodeOfKind(pipeline, "mapping"))
        .containsEntry(
            "mappingRef", lineFor(lines, CADASTRE_MAPPING_URN).get("versionedUrn").asString());
    Map<String, Object> sink = storedContent(lineFor(lines, TREE_TABLE_URN));
    assertThat(sink.get("tables"))
        .asInstanceOf(InstanceOfAssertFactories.list(Map.class))
        .singleElement()
        .satisfies(table -> {
          assertThat(table.get("name")).isEqualTo("street_trees");
          assertThat(table.get("element"))
              .isEqualTo(lineFor(lines, STREET_TREE_URN).get("versionedUrn").asString());
          assertThat(nodeOfKind(pipeline, "sink")).containsEntry("tableId", table.get("id"));
        });
    assertThat(nodeOfKind(pipeline, "sink"))
        .containsEntry("sinkRef", lineFor(lines, TREE_TABLE_URN).get("urn").asString() + ":latest");
    assertThat(lineFor(lines, TREES_LAYER_URN).get("name").asString()).isEqualTo("street_trees");
    JsonNode dataSet =
        json(get("/datasets/" + lineFor(lines, DATASET_URN).get("shellId").asString()).getBody());
    assertThat(dataSet.get("dataSetStatus").asString()).isEqualTo("DRAFT");
  }

  @Test
  @DisplayName("POST installs a data flow into a FROST sink with its port")
  void install_whenPackageWritesToFrost_bindsTheSinkToTheStructureCopy() {
    DataPool pool = portalData.dataPool();

    ResponseEntity<String> installed =
        post(
            request(
                pool.getId(),
                "air-quality",
                member("datastructure", MEASUREMENT_URN, "Air measurement", "Raw", measurement()),
                member("datastructure", STATION_URN, "Air station", "SensorThings", station()),
                airFeed(),
                member(
                    "dataset",
                    AIR_DATASET_URN,
                    "Air quality",
                    "Air quality of the stations",
                    Map.of("openDataAccess", false)),
                airMapping(),
                sensorStore(),
                airImport()));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    assertThat(lines)
        .extracting(line -> line.get("artifactType").asString())
        .containsExactly(
            "DATA_STRUCTURE",
            "DATA_STRUCTURE",
            "DATA_SOURCE",
            "DATA_SET",
            "MAPPING",
            "DATA_SINK",
            "PIPELINE");
    assertThat(nodeOfKind(storedContent(lineFor(lines, AIR_IMPORT_URN)), "sink"))
        .containsEntry(
            "sinkRef", lineFor(lines, SENSOR_STORE_URN).get("urn").asString() + ":latest")
        .containsEntry("port", "ThingTree")
        .containsEntry("element", lineFor(lines, STATION_URN).get("versionedUrn").asString());
  }

  @Test
  @DisplayName("POST installs a data flow that reads an API call, and DELETE removes it")
  void install_whenAPipelineReadsAnApiCall_bindsItToTheNewApiCall() {
    DataPool pool = portalData.dataPool();

    ResponseEntity<String> installed =
        post(
            request(
                pool.getId(),
                PACKAGE_ID,
                member("Tree cadastre", treeModel()),
                member("datastructure", ROW_URN, "Cadastre row", "One row", rowModel()),
                member("datastructure", STREET_TREE_URN, "Street tree", "One tree", treeTarget()),
                httpSource(
                    Map.of("id", "trees", "name", "Trees", "path", "/trees"),
                    Map.of("id", "rows", "name", "Rows", "path", "/rows", "element", ROW_URN)),
                dataSet(),
                cadastreMapping(),
                treeTable(),
                cadastreImport(Map.of("sourceRef", SOURCE_URN, "apiCallId", "rows"))));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    String source = "/datasources/" + shellIdOf(lines, SOURCE_URN);
    JsonNode apiCalls = json(get(source).getBody()).at("/connector/apiCalls");
    assertThat(apiCalls.size()).isEqualTo(2);
    assertThat(apiCalls.at("/0/name").asString()).isEqualTo("Trees");
    assertThat(apiCalls.at("/0/dataStructureVersionId").asString("")).isEmpty();
    assertThat(apiCalls.at("/1/name").asString()).isEqualTo("Rows");
    assertThat(apiCalls.at("/1/dataStructureVersionId").asString())
        .isEqualTo(onlyVersionIdOf(shellIdOf(lines, ROW_URN)).toString());
    assertThat(nodeOfKind(storedContent(lineFor(lines, CADASTRE_IMPORT_URN)), "source"))
        .containsEntry("sourceRef", lineFor(lines, SOURCE_URN).get("urn").asString() + ":latest")
        .containsEntry("apiCallId", apiCalls.at("/1/id").asString());

    String id = json(installed.getBody()).get("id").asString();
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(get(source).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(dataStructureRepository.existsById(shellIdOf(lines, ROW_URN))).isFalse();
  }

  @Test
  @DisplayName("POST installs two Datasets of one package, and DELETE removes both")
  void install_whenPackageHasTwoDataSets_createsBothAndUninstallRemovesBoth() {
    DataPool pool = portalData.dataPool();
    Map<String, Object> parkApi =
        member(
            "api",
            PARKS_API_URN,
            "Park API",
            null,
            Map.of("name", "Park API", "slug", "parks", "standard", "CUSTOM"));
    parkApi.put("dataSetRef", PARKS_DATASET_URN);
    Map<String, Object> treeApi = customTreeApi();
    treeApi.put("dataSetRef", DATASET_URN);

    ResponseEntity<String> installed =
        post(
            request(
                pool.getId(),
                "trees-and-parks",
                dataSet(),
                member(
                    "dataset",
                    PARKS_DATASET_URN,
                    "Parks",
                    "Parks of the district",
                    Map.of("openDataAccess", false)),
                treeApi,
                parkApi));

    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    assertThat(lines)
        .extracting(line -> line.get("artifactType").asString())
        .containsExactly("DATA_SET", "DATA_SET", "NAMED_API", "NAMED_API");
    JsonNode trees = json(get("/datasets/" + shellIdOf(lines, DATASET_URN)).getBody());
    assertThat(trees.at("/namedApis/0/slug").asString()).isEqualTo("map");
    assertThat(trees.get("namedApis").size()).isEqualTo(1);
    JsonNode parks = json(get("/datasets/" + shellIdOf(lines, PARKS_DATASET_URN)).getBody());
    assertThat(parks.at("/namedApis/0/slug").asString()).isEqualTo("parks");
    assertThat(parks.get("namedApis").size()).isEqualTo(1);

    String id = json(installed.getBody()).get("id").asString();
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(get("/datasets/" + shellIdOf(lines, DATASET_URN)).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(get("/datasets/" + shellIdOf(lines, PARKS_DATASET_URN)).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  @DisplayName("DELETE removes the artifacts of a whole use case and keeps the record")
  void uninstall_whenUseCaseIsDraft_removesItsArtifactsAndKeepsTheRecord() {
    DataPool pool = portalData.dataPool();
    ResponseEntity<String> installed = post(treeMapRequest(pool.getId()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    String id = json(installed.getBody()).get("id").asString();
    List<JsonNode> lines = linesOf(installed);

    ResponseEntity<String> uninstalled = delete("/use-cases/" + id);

    assertThat(uninstalled.getStatusCode())
        .as("%s", uninstalled.getBody())
        .isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(useCaseRepository.findById(UUID.fromString(id)).orElseThrow().isUninstalled())
        .isTrue();
    assertThat(json(get("/use-cases/" + id).getBody()).get("artifacts").size())
        .isEqualTo(lines.size());
    assertThat(get("/datasets/" + shellIdOf(lines, DATASET_URN)).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(get("/datasources/" + shellIdOf(lines, CADASTRE_URN)).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(dataStructureRepository.existsById(shellIdOf(lines, ROW_URN))).isFalse();
    assertThat(dataStructureRepository.existsById(shellIdOf(lines, STREET_TREE_URN))).isFalse();
    assertThat(registry.fetchStoredModel(lineFor(lines, ROW_URN).get("urn").asString())).isEmpty();
    assertThat(
            registry.fetchPayload(
                lineFor(lines, CADASTRE_MAPPING_URN).get("versionedUrn").asString()))
        .isEmpty();
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
  }

  @Test
  @DisplayName("POST installs a package again after its uninstall")
  void install_whenPackageWasUninstalled_installsItAgain() {
    ResponseEntity<String> first = post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));
    assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(delete("/use-cases/" + json(first.getBody()).get("id").asString()).getStatusCode())
        .isEqualTo(HttpStatus.NO_CONTENT);

    ResponseEntity<String> again = post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));

    assertThat(again.getStatusCode()).as("%s", again.getBody()).isEqualTo(HttpStatus.CREATED);
    assertThat(useCaseRepository.count()).isEqualTo(2);
    assertThat(useCaseRepository.existsActive(PACKAGE_ID, null)).isTrue();
  }

  @Test
  @DisplayName("DELETE refuses a use case with a released Data source and changes nothing")
  void uninstall_whenDataSourceIsReleased_returnsConflictAndRemovesNothing() {
    DataPool pool = portalData.dataPool();
    ResponseEntity<String> installed =
        post(request(pool.getId(), PACKAGE_ID, member("Tree cadastre", treeModel()), sqlSource()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    UUID sourceId = shellIdOf(lines, SOURCE_URN);
    DataSource source = dataSourceRepository.findById(sourceId).orElseThrow();
    source.setDataSourceStatus(DataSourceStatus.AVAILABLE);
    dataSourceRepository.save(source);

    ResponseEntity<String> refused =
        delete("/use-cases/" + json(installed.getBody()).get("id").asString());

    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(dataSourceRepository.existsById(sourceId)).isTrue();
    assertThat(dataStructureRepository.existsById(shellIdOf(lines, FOREIGN_URN))).isTrue();
    assertThat(useCaseRepository.existsActive(PACKAGE_ID, pool.getId())).isTrue();
  }

  @Test
  @DisplayName("DELETE refuses a use case with a version that the install did not create")
  void uninstall_whenDataStructureHasAnotherVersion_returnsConflictUntilItIsDeleted() {
    ResponseEntity<String> installed =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    String id = json(installed.getBody()).get("id").asString();
    UUID structureId = shellIdOf(linesOf(installed), FOREIGN_URN);
    String versions = "/datastructures/" + structureId + "/versions";
    ResponseEntity<String> added = post(versions, Map.of("versionIncrement", "MINOR"));
    assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);

    ResponseEntity<String> refused = delete("/use-cases/" + id);

    assertThat(refused.getStatusCode()).as("%s", refused.getBody()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getBody()).contains("has a version that the use case did not create");
    assertThat(dataStructureRepository.existsById(structureId)).isTrue();
    assertThat(useCaseRepository.existsActive(PACKAGE_ID, null)).isTrue();

    String addedId = json(added.getBody()).get("id").asString();
    assertThat(delete(versions + "/" + addedId).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(dataStructureRepository.existsById(structureId)).isFalse();
  }

  @Test
  @DisplayName(
      "DELETE refuses a use case with a new version that has the number of the installed one")
  void uninstall_whenAUserReplacedTheInstalledVersion_returnsConflict() {
    ResponseEntity<String> installed =
        post(request(PACKAGE_ID, member("Tree cadastre", treeModel())));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    String id = json(installed.getBody()).get("id").asString();
    UUID structureId = shellIdOf(linesOf(installed), FOREIGN_URN);
    String versions = "/datastructures/" + structureId + "/versions";
    assertThat(delete(versions + "/" + onlyVersionIdOf(structureId)).getStatusCode())
        .isEqualTo(HttpStatus.NO_CONTENT);
    ResponseEntity<String> added =
        post(
            versions,
            Map.of("versionIncrement", "MAJOR", "modelName", "Own work", "model", ownWork()));
    assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);
    // The platform gives the number and the URN of the deleted version out again.
    String addedId = json(added.getBody()).get("id").asString();
    assertThat(modelUrnOf(addedId))
        .isEqualTo(lineFor(linesOf(installed), FOREIGN_URN).get("versionedUrn").asString());

    ResponseEntity<String> refused = delete("/use-cases/" + id);

    assertThat(refused.getStatusCode()).as("%s", refused.getBody()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getBody()).contains("has a version that the use case did not create");
    assertThat(dataStructureRepository.existsById(structureId)).isTrue();
  }

  @Test
  @DisplayName("DELETE removes Data structures that reference each other since the install")
  void uninstall_whenAUserAddedAReferenceBetweenTheStructures_removesBoth() {
    ResponseEntity<String> installed =
        post(
            request(
                PACKAGE_ID,
                member("datastructure", ROW_URN, "Row", "A cadastre row", rowModel()),
                member("datastructure", STREET_TREE_URN, "Tree", "A street tree", treeTarget())));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    UUID rowId = shellIdOf(lines, ROW_URN);
    UUID treeId = shellIdOf(lines, STREET_TREE_URN);
    // The install created the row first, so its reverse order removes the tree before the row.
    String treeUrn = lineFor(lines, STREET_TREE_URN).get("versionedUrn").asString();
    registry.overwriteModel(
        lineFor(lines, ROW_URN).get("versionedUrn").asString(),
        rowId,
        "Row",
        libraryWith(Map.of("$ref", treeUrn)),
        null);

    ResponseEntity<String> uninstalled =
        delete("/use-cases/" + json(installed.getBody()).get("id").asString());

    assertThat(uninstalled.getStatusCode())
        .as("%s", uninstalled.getBody())
        .isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(dataStructureRepository.existsById(rowId)).isFalse();
    assertThat(dataStructureRepository.existsById(treeId)).isFalse();
  }

  @Test
  @DisplayName("DELETE refuses a use case with a style that the install did not create")
  void uninstall_whenDataSetHasAnotherStyle_returnsConflictUntilItIsDeleted() {
    DataPool pool = portalData.dataPool();
    ResponseEntity<String> installed = post(request(pool.getId(), PACKAGE_ID, dataSet()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    String id = json(installed.getBody()).get("id").asString();
    UUID dataSetId = shellIdOf(linesOf(installed), DATASET_URN);
    String styles = "/datasets/" + dataSetId + "/styles";
    ResponseEntity<String> added =
        post(styles, style(ORANGE_URN, "trees-orange", "#EF6C00").get("content"));
    assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);

    ResponseEntity<String> refused = delete("/use-cases/" + id);

    assertThat(refused.getStatusCode()).as("%s", refused.getBody()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getBody()).contains("artifacts that the use case did not create: style.");
    assertThat(get("/datasets/" + dataSetId).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(useCaseRepository.existsActive(PACKAGE_ID, pool.getId())).isTrue();

    String addedId = json(added.getBody()).get("id").asString();
    assertThat(delete(styles + "/" + addedId).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(get("/datasets/" + dataSetId).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  @DisplayName("DELETE refuses a use case with a table that the install did not create")
  void uninstall_whenDataSinkHasAnotherTable_returnsConflictUntilItIsDeleted() {
    ResponseEntity<String> installed = post(treeMapRequest(portalData.dataPool().getId()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    List<JsonNode> lines = linesOf(installed);
    String id = json(installed.getBody()).get("id").asString();
    String sink =
        "/datasets/"
            + shellIdOf(lines, DATASET_URN)
            + "/datasinks/"
            + shellIdOf(lines, TREE_TABLE_URN);
    Map<String, Object> table =
        Map.of(
            "id",
            json(get(sink).getBody()).at("/configuration/tables/0/id").asString(),
            "name",
            "street_trees",
            "element",
            lineFor(lines, STREET_TREE_URN).get("versionedUrn").asString());
    Map<String, Object> ownTable = Map.of("name", "felled_trees", "element", table.get("element"));
    putTables(sink, List.of(table, ownTable));

    ResponseEntity<String> refused = delete("/use-cases/" + id);

    assertThat(refused.getStatusCode()).as("%s", refused.getBody()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getBody()).contains("artifacts that the use case did not create: table.");

    putTables(sink, List.of(table));
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
  }

  @Test
  @DisplayName("DELETE refuses a use case with a dashboard, because an install creates none")
  void uninstall_whenDataSetHasADashboard_returnsConflictUntilItIsDeleted() {
    ResponseEntity<String> installed =
        post(request(portalData.dataPool().getId(), PACKAGE_ID, dataSet()));
    assertThat(installed.getStatusCode())
        .as("%s", installed.getBody())
        .isEqualTo(HttpStatus.CREATED);
    String id = json(installed.getBody()).get("id").asString();
    UUID dataSetId = shellIdOf(linesOf(installed), DATASET_URN);
    String dashboards = "/datasets/" + dataSetId + "/visualizations";
    ResponseEntity<String> added =
        post(dashboards, Map.of("visualizationType", "DASHBOARD", "name", "Trees by district"));
    assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);

    ResponseEntity<String> refused = delete("/use-cases/" + id);

    assertThat(refused.getStatusCode()).as("%s", refused.getBody()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(refused.getBody())
        .contains("artifacts that the use case did not create: dashboard.");
    String addedId = json(added.getBody()).get("id").asString();
    // The API hides a dashboard that is not published, so the test reads the row.
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from dashboards where id = ?",
                Integer.class,
                UUID.fromString(addedId)))
        .isEqualTo(1);
    assertThat(delete(dashboards + "/" + addedId).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(delete("/use-cases/" + id).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
  }

  @Test
  @DisplayName("DELETE returns 404 for a use case that does not exist")
  void uninstall_whenUseCaseIsUnknown_returnsNotFound() {
    assertThat(delete("/use-cases/" + UUID.randomUUID()).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  @DisplayName("The database keeps a new record of a package next to an uninstalled one")
  void saveAndFlush_whenRecordOfThePackageIsUninstalled_keepsBothRecords() {
    UseCase uninstalled = useCaseOf(PACKAGE_ID);
    uninstalled.setUninstalledAt(LocalDateTime.now());
    useCaseRepository.saveAndFlush(uninstalled);

    useCaseRepository.saveAndFlush(useCaseOf(PACKAGE_ID));

    assertThat(useCaseRepository.count()).isEqualTo(2);
  }

  /** The tree map package: two Data structures, the data flow into a table, and its map. */
  private static Map<String, Object> treeMapRequest(UUID datapoolId) {
    return request(
        datapoolId,
        "tree-map",
        member("datastructure", ROW_URN, "Cadastre row", "One row", rowModel()),
        member("datastructure", STREET_TREE_URN, "Street tree", "One tree", treeTarget()),
        cadastreSource(),
        dataSet(),
        treeMap(),
        cadastreMapping(),
        treeTable(),
        cadastreImport(),
        style(GREEN_URN, "trees-green", "#2E7D32"),
        style(ORANGE_URN, "trees-orange", "#EF6C00"),
        treesLayer());
  }

  /**
   * A Data structure from another instance. The root and the member {@code Tree} carry the URNs of
   * that instance. {@code Tree} references {@code Location} in the same document.
   */
  private static Map<String, Object> treeModel() {
    return Map.of(
        "$schema",
        SCHEMA,
        "$id",
        FOREIGN_URN,
        "title",
        "Tree cadastre",
        "type",
        "object",
        "properties",
        Map.of("tree", Map.of("$ref", "#/$defs/Tree")),
        "$defs",
        Map.of(
            "Tree",
            Map.of(
                "$id",
                "urn:core:platform:civitas:element:common:" + FOREIGN_ELEMENT_UUID,
                "type",
                "object",
                "properties",
                Map.of("location", Map.of("$ref", "#/$defs/Location"))),
            "Location",
            Map.of("type", "object", "properties", Map.of("district", Map.of("type", "string")))));
  }

  /**
   * A Data structure that is a {@code $defs} library already, with a description in its document.
   * Most packages carry their Data structures in this form.
   */
  private static Map<String, Object> treeLibrary() {
    return Map.of(
        "$schema",
        SCHEMA,
        "$id",
        FOREIGN_URN,
        "title",
        "Tree cadastre",
        "description",
        "The trees of the city",
        "$ref",
        "#/$defs/Tree",
        "$defs",
        Map.of(
            "Tree",
            Map.of("type", "object", "properties", Map.of("species", Map.of("type", "string")))));
  }

  /** A model that a user stores in a version of their own. */
  private static Map<String, Object> ownWork() {
    return libraryWith(Map.of("type", "string"));
  }

  /** A {@code $defs} library whose root member has one property with the schema. */
  private static Map<String, Object> libraryWith(Map<String, Object> property) {
    return Map.of(
        "$schema",
        SCHEMA,
        "$ref",
        "#/$defs/Entry",
        "$defs",
        Map.of("Entry", Map.of("type", "object", "properties", Map.of("entry", property))));
  }

  private static Map<String, Object> parkModel() {
    return Map.of(
        "$schema",
        SCHEMA,
        "title",
        "Park register",
        "type",
        "object",
        "properties",
        Map.of("name", Map.of("type", "string")));
  }

  private static Map<String, Object> rowModel() {
    return objectSchema(
        ROW_URN,
        "Cadastre row",
        Map.of(
            "tree_id", Map.of("type", "string"),
            "species", Map.of("type", "string"),
            "lon", Map.of("type", "number"),
            "lat", Map.of("type", "number")));
  }

  private static Map<String, Object> treeTarget() {
    return objectSchema(
        STREET_TREE_URN,
        "Street tree",
        Map.of(
            "treeId", Map.of("type", "string"),
            "species", Map.of("type", "string"),
            "position", Map.of("type", "object")));
  }

  private static Map<String, Object> measurement() {
    return objectSchema(
        MEASUREMENT_URN,
        "Air measurement",
        Map.of("stationId", Map.of("type", "string"), "pm25", Map.of("type", "number")));
  }

  private static Map<String, Object> station() {
    return objectSchema(
        STATION_URN,
        "Air station",
        Map.of("name", Map.of("type", "string"), "properties", Map.of("type", "object")));
  }

  private static Map<String, Object> objectSchema(
      String id, String title, Map<String, Object> properties) {
    return Map.of(
        "$schema", SCHEMA, "$id", id, "title", title, "type", "object", "properties", properties);
  }

  private static Map<String, Object> cadastreSource() {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", DATASOURCE_SCHEMA);
    document.put("id", CADASTRE_URN);
    document.put("title", "Cadastre database");
    document.put("description", "Reads the tree cadastre from the database of the city");
    document.put("connectionType", "sql");
    document.put("element", ROW_URN);
    document.put("driver", "postgres");
    document.put("dsn", "postgres://cadastre-db:5432/cadastre");
    document.put("table", "cadastre.trees");
    document.put("columns", List.of("tree_id", "species", "lon", "lat"));
    return member("datasource", CADASTRE_URN, null, null, document);
  }

  private static Map<String, Object> airFeed() {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", DATASOURCE_SCHEMA);
    document.put("id", AIR_FEED_URN);
    document.put("title", "Air measurement feed");
    document.put("description", "Receives the measurements of the stations from the broker");
    document.put("connectionType", "mqtt");
    document.put("element", MEASUREMENT_URN);
    document.put("urls", List.of("tcp://broker:1883"));
    document.put("topics", List.of("air-quality/+"));
    document.put("qos", 1);
    return member("datasource", AIR_FEED_URN, null, null, document);
  }

  private static Map<String, Object> cadastreMapping() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("$.treeId", "$.tree_id");
    fields.put("$.species", "$.species");
    fields.put("$.position", Map.of("op", "geoPoint", "lon", "$.lon", "lat", "$.lat"));
    return member(
        "mapping",
        CADASTRE_MAPPING_URN,
        "Cadastre to street tree",
        null,
        Map.of(
            "title",
            "Cadastre to street tree",
            "source",
            ROW_URN,
            "target",
            STREET_TREE_URN,
            "fields",
            fields));
  }

  private static Map<String, Object> airMapping() {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("$.properties.reference", "$.stationId");
    fields.put(
        "$.name",
        Map.of(
            "op",
            "concat",
            "separator",
            " ",
            "inputs",
            List.of(Map.of("op", "const", "value", "Station"), "$.stationId")));
    return member(
        "mapping",
        AIR_MAPPING_URN,
        "Measurement to station",
        null,
        Map.of(
            "title",
            "Measurement to station",
            "source",
            MEASUREMENT_URN,
            "target",
            STATION_URN,
            "fields",
            fields));
  }

  private static Map<String, Object> treeTable() {
    return member(
        "datasink",
        TREE_TABLE_URN,
        null,
        null,
        Map.of(
            "$schema",
            "https://civitasconnect.digital/core/datasink/v1",
            "id",
            TREE_TABLE_URN,
            "title",
            "Tree table",
            "description",
            "Writes the trees into a table with a geometry column",
            "connectionType",
            "postgis",
            "tables",
            List.of(
                Map.of("id", TREE_TABLE_ID, "name", "street_trees", "element", STREET_TREE_URN))));
  }

  /** A FROST sink. The sink node of the pipeline has the port and the Data structure. */
  private static Map<String, Object> sensorStore() {
    return member(
        "datasink",
        SENSOR_STORE_URN,
        null,
        null,
        Map.of(
            "$schema",
            "https://civitasconnect.digital/core/datasink/v1",
            "id",
            SENSOR_STORE_URN,
            "title",
            "Sensor store",
            "connectionType",
            "frost"));
  }

  /** The pipeline of the tree map: a cron trigger, the source, the mapping and the sink. */
  private static Map<String, Object> cadastreImport() {
    return cadastreImport(Map.of("sourceRef", CADASTRE_URN));
  }

  private static Map<String, Object> cadastreImport(Map<String, Object> source) {
    List<Map<String, Object>> nodes =
        List.of(
            node("n-start", "start", Map.of()),
            node(
                "n-cron",
                "cron",
                Map.of("cronExpression", "0 * * * * ?", "cronPreview", "every minute")),
            node("n-source", "source", source),
            node("n-mapping", "mapping", Map.of("mappingRef", CADASTRE_MAPPING_URN)),
            node("n-sink", "sink", Map.of("sinkRef", TREE_TABLE_URN, "tableId", TREE_TABLE_ID)),
            node("n-end", "end", Map.of()));
    return member(
        "pipeline",
        CADASTRE_IMPORT_URN,
        "Cadastre import",
        "Reads the cadastre each minute and writes the trees into the table",
        Map.of("nodes", nodes, "edges", edgesThrough(nodes)));
  }

  /**
   * The pipeline of the air quality package: the feed, the mapping and the FROST sink with the port
   * that a find-or-create of the whole SensorThings tree needs.
   */
  private static Map<String, Object> airImport() {
    List<Map<String, Object>> nodes =
        List.of(
            node("n-start", "start", Map.of()),
            node("n-source", "source", Map.of("sourceRef", AIR_FEED_URN)),
            node("n-mapping", "mapping", Map.of("mappingRef", AIR_MAPPING_URN)),
            node(
                "n-sink",
                "sink",
                Map.of("sinkRef", SENSOR_STORE_URN, "port", "ThingTree", "element", STATION_URN)),
            node("n-end", "end", Map.of()));
    return member(
        "pipeline",
        AIR_IMPORT_URN,
        "Air quality import",
        null,
        Map.of("nodes", nodes, "edges", edgesThrough(nodes)));
  }

  private static Map<String, Object> node(String id, String kind, Map<String, Object> fields) {
    Map<String, Object> node = new LinkedHashMap<>();
    node.put("id", id);
    node.put("kind", kind);
    node.put("label", id);
    node.putAll(fields);
    node.put("x-ui-position", Map.of("x", 0, "y", 120));
    return node;
  }

  /** The edges that connect the nodes in their order. */
  private static List<Map<String, Object>> edgesThrough(List<Map<String, Object>> nodes) {
    List<Map<String, Object>> edges = new ArrayList<>();
    for (int index = 1; index < nodes.size(); index++) {
      Object source = nodes.get(index - 1).get("id");
      Object target = nodes.get(index).get("id");
      edges.add(Map.of("id", "e-" + index, "source", source, "target", target));
    }
    return edges;
  }

  private static Map<String, Object> style(String urn, String name, String color) {
    String sld =
        ("<StyledLayerDescriptor version=\"1.0.0\" xmlns=\"http://www.opengis.net/sld\">"
                + "<NamedLayer><Name>%s</Name><UserStyle><FeatureTypeStyle><Rule>"
                + "<PointSymbolizer><Graphic><Mark><WellKnownName>circle</WellKnownName><Fill>"
                + "<CssParameter name=\"fill\">%s</CssParameter></Fill></Mark><Size>12</Size>"
                + "</Graphic></PointSymbolizer></Rule></FeatureTypeStyle></UserStyle>"
                + "</NamedLayer></StyledLayerDescriptor>")
            .formatted(name, color);
    return member("style", urn, name, null, Map.of("name", name, "sldContent", sld));
  }

  /** The map layer of the trees, with its sink and its styles by their identities. */
  private static Map<String, Object> treesLayer() {
    Map<String, Object> box = Map.of("minX", 7.625, "minY", 51.95, "maxX", 7.645, "maxY", 51.972);
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("layerName", "street_trees");
    document.put("title", "Street trees");
    document.put("description", "The street trees of the district");
    document.put("keywords", List.of("tree", "green"));
    document.put("sinkRef", TREE_TABLE_URN);
    document.put("tableId", TREE_TABLE_ID);
    document.put("attribute", List.of("treeId", "species", "position"));
    document.put("geometryColumnRef", "position");
    document.put("defaultStyleRef", GREEN_URN);
    document.put("alternativeStyleRefs", List.of(ORANGE_URN));
    document.put("crs", "EPSG:4326");
    document.put("nativeBoundingBox", box);
    document.put("latLonBoundingBox", box);
    return member("layer", TREES_LAYER_URN, "street_trees", null, document);
  }

  /**
   * An SQL Data source as a package carries it: the connector with a secret in clear text, and the
   * Data structure by its identity in the package.
   */
  private static Map<String, Object> sqlSource() {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", DATASOURCE_SCHEMA);
    document.put("id", SOURCE_URN);
    document.put("title", "Tree database");
    document.put("description", "Reads the trees from the database of the city");
    document.put("connectionType", "sql");
    document.put("element", FOREIGN_URN);
    document.put("driver", "postgres");
    document.put("dsn", "postgres://trees-db:5432/city");
    document.put("table", "cadastre.trees");
    document.put("columns", List.of("tree_id", "species"));
    document.put("user", "cadastre");
    document.put("password", "cadastre");
    return member("datasource", SOURCE_URN, null, null, document);
  }

  /** An HTTP Data source with the API calls, as a package carries it. */
  @SafeVarargs
  private static Map<String, Object> httpSource(Map<String, Object>... apiCalls) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", DATASOURCE_SCHEMA);
    document.put("id", SOURCE_URN);
    document.put("title", "Tree service");
    document.put("description", "Reads the trees from the service of the city");
    document.put("connectionType", "http");
    document.put("element", FOREIGN_URN);
    document.put("baseUrl", "https://trees.example.org/v1");
    document.put("apiCalls", List.of(apiCalls));
    return member("datasource", SOURCE_URN, null, null, document);
  }

  /** An MQTT Data source as a package carries it, with the other keys added to the document. */
  private static Map<String, Object> mqttSource(Map<String, Object> otherKeys) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", DATASOURCE_SCHEMA);
    document.put("id", FEED_URN);
    document.put("title", "Air quality feed");
    document.put("description", "Receives the measurements of the stations from the broker");
    document.put("connectionType", "mqtt");
    document.put("element", FOREIGN_URN);
    document.put("urls", List.of("tcp://broker:1883"));
    document.put("topics", List.of("air-quality/+"));
    document.put("qos", 1);
    document.putAll(otherKeys);
    return member("datasource", FEED_URN, null, null, document);
  }

  private static Map<String, Object> dataSet() {
    return member(
        "dataset",
        DATASET_URN,
        "Street trees",
        "Street trees of the district",
        Map.of("openDataAccess", false));
  }

  private static Map<String, Object> treeMap() {
    return member(
        "api",
        API_URN,
        "Tree map",
        null,
        Map.of(
            "name",
            "Tree map",
            "slug",
            "map",
            "standard",
            "OWS",
            "description",
            "The street trees as a map service"));
  }

  /** A named API of a standard that no Data sink backs, so the Dataset needs no Data sink. */
  private static Map<String, Object> customTreeApi() {
    return member(
        "api",
        API_URN,
        "Tree map",
        null,
        Map.of(
            "name",
            "Tree map",
            "slug",
            "map",
            "standard",
            "CUSTOM",
            "description",
            "The street trees through a custom API"));
  }

  private static Map<String, Object> member(String name, Map<String, Object> model) {
    return member("datastructure", FOREIGN_URN, name, "Installed by the integration test", model);
  }

  private static Map<String, Object> member(
      String kind, String urn, String name, String description, Map<String, Object> content) {
    Map<String, Object> member = new LinkedHashMap<>();
    member.put("kind", kind);
    member.put("urn", urn);
    if (name != null) {
      member.put("name", name);
    }
    if (description != null) {
      member.put("description", description);
    }
    member.put("content", content);
    return member;
  }

  @SafeVarargs
  private static Map<String, Object> request(String packageId, Map<String, Object>... members) {
    return request(null, packageId, members);
  }

  @SafeVarargs
  private static Map<String, Object> request(
      UUID datapoolId, String packageId, Map<String, Object>... members) {
    Map<String, Object> request = new LinkedHashMap<>();
    if (datapoolId != null) {
      request.put("datapoolId", datapoolId.toString());
    }
    request.put(
        "package",
        Map.of("id", packageId, "version", "1.0.0", "members", inTheOnlyDataSet(members)));
    return request;
  }

  /**
   * Most test packages have one Dataset. Their helpers build the members once for all packages, so
   * this adds the {@code dataSetRef} of the only Dataset to each member of a Dataset that names
   * none, as a package does. A test with several Datasets names them itself.
   */
  @SafeVarargs
  private static List<Map<String, Object>> inTheOnlyDataSet(Map<String, Object>... members) {
    List<Object> dataSets =
        Arrays.stream(members)
            .filter(member -> "dataset".equals(member.get("kind")))
            .map(member -> member.get("urn"))
            .toList();
    List<Map<String, Object>> named = new ArrayList<>();
    for (Map<String, Object> member : members) {
      Map<String, Object> copy = new LinkedHashMap<>(member);
      if (dataSets.size() == 1
          && PART_OF_DATASET.contains(String.valueOf(copy.get("kind")))
          && !copy.containsKey("dataSetRef")) {
        copy.put("dataSetRef", dataSets.getFirst());
      }
      named.add(copy);
    }
    return named;
  }

  private static UseCase useCaseOf(String packageId) {
    return useCaseOf(packageId, null);
  }

  private static UseCase useCaseOf(String packageId, UUID datapoolId) {
    UseCase useCase = new UseCase();
    useCase.setPackageId(packageId);
    useCase.setPackageVersion("1.0.0");
    useCase.setDatapoolId(datapoolId);
    return useCase;
  }

  private static JsonNode onlyLine(JsonNode useCase) {
    JsonNode lines = useCase.get("artifacts");
    assertThat(lines.size()).isEqualTo(1);
    return lines.get(0);
  }

  private static List<JsonNode> linesOf(ResponseEntity<String> installed) {
    List<JsonNode> lines = new ArrayList<>();
    json(installed.getBody()).get("artifacts").forEach(lines::add);
    return lines;
  }

  /** The line of the artifact that the install created from the member with the identity. */
  private static JsonNode lineFor(List<JsonNode> lines, String origin) {
    return lines.stream()
        .filter(line -> origin.equals(line.get("origin").asString()))
        .findFirst()
        .orElseThrow();
  }

  /** The shell id of the artifact that the install created from the member with the identity. */
  private static UUID shellIdOf(List<JsonNode> lines, String origin) {
    return UUID.fromString(lineFor(lines, origin).get("shellId").asString());
  }

  /** The id of the version of a Data structure that has only one. */
  private UUID onlyVersionIdOf(UUID structureId) {
    return jdbcTemplate.queryForObject(
        "select id from data_structure_versions where data_structure_id = ?",
        UUID.class,
        structureId);
  }

  private String modelUrnOf(String versionId) {
    return jdbcTemplate.queryForObject(
        "select model_urn from data_structure_versions where id = ?",
        String.class,
        UUID.fromString(versionId));
  }

  /** The document that the registry keeps for the version of a line. */
  private Map<String, Object> storedContent(JsonNode line) {
    return registry.fetchPayload(line.get("versionedUrn").asString()).orElseThrow().content();
  }

  /**
   * The number of artifacts in the tables of the registry. After a failed install the test knows no
   * URN of what the install created, so it compares the numbers before and after.
   */
  private long registryArtifacts() {
    return jdbcTemplate.queryForObject("select count(*) from model_forge.artifact", Long.class);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> nodeOfKind(Map<String, Object> pipeline, String kind) {
    return ((List<Map<String, Object>>) pipeline.get("nodes"))
        .stream().filter(node -> kind.equals(node.get("kind"))).findFirst().orElseThrow();
  }

  /**
   * The shape of a stored model. The install stores a model with a shape as a {@code $defs}
   * library, whose top-level {@code $ref} names the member with the shape, in the library or in the
   * registry.
   */
  @SuppressWarnings("unchecked")
  private Map<String, Object> shapeOf(Map<String, Object> model) {
    if (model.containsKey("properties") || !(model.get("$ref") instanceof String reference)) {
      return model;
    }
    String local = "#/$defs/";
    if (reference.startsWith(local)) {
      Map<String, Object> members = (Map<String, Object>) model.get("$defs");
      return shapeOf((Map<String, Object>) members.get(reference.substring(local.length())));
    }
    return shapeOf(
        registry.fetchStoredModel(registry.logicalUrn(reference)).orElseThrow().content());
  }

  /** The {@code $ref} of a property of a stored document. */
  @SuppressWarnings("unchecked")
  private static String referenceOf(Map<String, Object> document, String property) {
    Map<String, Object> properties = (Map<String, Object>) document.get("properties");
    return (String) ((Map<String, Object>) properties.get(property)).get("$ref");
  }

  private HttpHeaders authHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.set(AllowedScopesFilter.HEADER_NAME, "*");
    headers.setContentType(MediaType.APPLICATION_JSON);
    return headers;
  }

  /** Replaces the tables of a Data sink, as the editor of the portal does. */
  private void putTables(String sink, List<Map<String, Object>> tables) {
    ResponseEntity<String> changed =
        send(
            sink,
            HttpMethod.PUT,
            new HttpEntity<>(
                Map.of(
                    "name",
                    "Tree table",
                    "dataSinkType",
                    "POSTGIS",
                    "configuration",
                    Map.of("tables", tables)),
                authHeaders()),
            String.class);
    assertThat(changed.getStatusCode()).as("%s", changed.getBody()).isEqualTo(HttpStatus.OK);
  }

  private ResponseEntity<String> post(Object body) {
    return post("/use-cases", body);
  }

  private ResponseEntity<String> post(String path, Object body) {
    return send(path, HttpMethod.POST, new HttpEntity<>(body, authHeaders()), String.class);
  }

  private ResponseEntity<String> get(String path) {
    return send(path, HttpMethod.GET, new HttpEntity<>(authHeaders()), String.class);
  }

  private ResponseEntity<String> delete(String path) {
    return send(path, HttpMethod.DELETE, new HttpEntity<>(authHeaders()), String.class);
  }

  private static JsonNode json(String body) {
    return new ObjectMapper().readTree(body);
  }
}
