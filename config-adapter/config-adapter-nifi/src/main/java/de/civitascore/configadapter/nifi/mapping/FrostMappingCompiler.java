/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.UpdateRecordProperty;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaEntity;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaJsonType;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaTarget;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.TargetKind;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConstNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConvertNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.CopyNode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Compiles a FROST-targeted {@link MappingConfig} — record-anchored paths of a Thing-shaped target
 * structure — into (a) flat {@code UpdateRecord} properties, one intermediate root-level record
 * field per mapped path, and (b) a {@link FrostPortPlan}: the one body of the selected port and
 * create-body templates the sink's linear find-or-create chain consumes.
 *
 * <p>Validation is mandatory here, not left to the runtime error sink: the saga/API path bypasses
 * the editor's validation, and a mapping missing a match key would deploy a flow that routes every
 * message to the error sink — an invisible permanent failure instead of a clear plan error. Thing
 * and Datastream follow two rules: the <b>match key</b> paths (from {@code x-core-primaryKey} under
 * the entity's {@code properties}, fallback {@code properties.reference}) must be mapped — the
 * Thing's always, the Datastream's once any Datastream/Observation path is touched — and the fixed
 * <b>create set</b> is all-or-nothing: all present makes the entity creatable (miss → POST), none
 * present leaves it lookup-only (miss → error sink). A Location is upserted after its Thing;
 * Observations are append-only. Runtime <em>data</em> errors (a malformed date, a wrong type) stay
 * error-sink territory; the deployed chain guards empty match-key values into the error sink before
 * any lookup.
 *
 * <p>Everything emitted is byte-deterministic: template keys follow the catalog order, flat keys
 * and capture properties follow the mapping's insertion order — never map iteration of unspecified
 * order.
 */
public class FrostMappingCompiler {

  /**
   * Flat keys must be valid as RecordPath/Avro field, JsonPath segment, attribute and EL ref. The
   * leaf part exists for readability only — the index prefix guarantees uniqueness — so it is
   * capped to keep the generated attribute names short in the NiFi UI; the exact bound is
   * arbitrary.
   */
  private static final int MAX_LEAF_LENGTH = 40;

  /**
   * The JSON literal of each value type a copy can declare, as a NiFi {@code matches} pattern (a
   * full match). Character classes in place of backslashes keep the pattern free of EL escapes.
   */
  private static final String NUMBER_PATTERN = "-?(0|[1-9][0-9]*)([.][0-9]+)?([eE][-+]?[0-9]+)?";

  private static final String BOOLEAN_PATTERN = "true|false";

  private static final Map<CopyValueType, String> JSON_LITERAL_PATTERNS =
      new EnumMap<>(
          Map.of(
              CopyValueType.INTEGER,
              "-?(0|[1-9][0-9]*)",
              CopyValueType.NUMBER,
              NUMBER_PATTERN,
              CopyValueType.BOOLEAN,
              BOOLEAN_PATTERN,
              CopyValueType.ANY,
              NUMBER_PATTERN + "|" + BOOLEAN_PATTERN));

  private final RecordPathCompiler recordPathCompiler;

  /**
   * One attribute of an entity's schema-derived {@code properties} bag: a {@link KeyAttribute} (the
   * match key — the one attribute marked {@code x-core-primaryKey}, fallback one named {@code
   * reference}) or a {@link FreeAttribute} (any other modelled attribute). The name of every
   * attribute must pass {@link StaTargetCatalog#isSafeKeyName(String)} (it reaches a template key,
   * and the key also a {@code $filter} URL) and must not be {@code properties} (it would shadow the
   * bag it lives in).
   */
  public sealed interface StaBagAttribute permits KeyAttribute, FreeAttribute {
    String name();

    /** The JSON type the value renders as. */
    StaJsonType type();

    private static void requireValidName(String name) {
      Objects.requireNonNull(name, "name");
      if (!StaTargetCatalog.isSafeKeyName(name)) {
        throw new IllegalArgumentException("unsafe properties attribute name: " + name);
      }
      if ("properties".equals(name)) {
        throw new IllegalArgumentException("a properties attribute must not be named 'properties'");
      }
    }
  }

  /**
   * The match key: a string identifier that renders quoted in the create body and also contributes
   * the entity's {@code $filter} term. Always {@link StaJsonType#STRING} — it is interpolated into
   * a {@code $filter} URL, so a non-string type is not representable.
   */
  public record KeyAttribute(String name) implements StaBagAttribute {
    public KeyAttribute {
      StaBagAttribute.requireValidName(name);
    }

    @Override
    public StaJsonType type() {
      return StaJsonType.STRING;
    }
  }

  /**
   * A free bag attribute rendered into the create body only (never the {@code $filter}): a scalar
   * is {@link StaJsonType#ANY} (its JSON type inferred from the mapped value), an {@code
   * object}/{@code array}/{@code $ref} is {@link StaJsonType#RAW_JSON} (embedded verbatim).
   */
  public record FreeAttribute(String name, StaJsonType type) implements StaBagAttribute {
    public FreeAttribute {
      StaBagAttribute.requireValidName(name);
      Objects.requireNonNull(type, "type");
    }
  }

  /**
   * The schema-derived bag of the mapping's target structure, per entity: every attribute the bag
   * declares, in declaration order. SensorThings keeps identifiers in the entity's bag — {@code
   * properties} everywhere but the Observation, which has {@code parameters} — and so may any
   * number of free attributes the tenant models alongside the key. Each entity's bag holds at most
   * one {@link KeyAttribute}.
   *
   * <p>Which of them carries anything follows the sink's port: a Thing-shaped structure (the {@code
   * Things} and {@code ThingTree} ports) fills {@code thing}, {@code location} and {@code
   * datastream}, an Observation-shaped one (the {@code Observations} port) fills {@code
   * observation} alone.
   *
   * @param thing the Thing's bag attributes (its match key is required for a Thing-shaped target)
   * @param location the Location's bag attributes (empty when the structure has no Locations class
   *     or no properties class under it); none is required, because the port gives a Location
   *     without a reference of its own the Thing's
   * @param datastream the Datastream's bag attributes (empty when the structure has no Datastreams
   *     class)
   * @param observation the Observation's {@code parameters} attributes; its match key is optional,
   *     because a measurement without one is appended rather than upserted
   * @param modelled one target per attribute of a class the structure models under a free
   *     SensorThings field — {@code properties}, {@code feature}, {@code resultQuality}, and a
   *     class nested in a bag. SensorThings leaves these fields free; the structure declares their
   *     shape, and each attribute is written into the field it sits under. Never a key, never
   *     required.
   */
  public record StaProperties(
      List<StaBagAttribute> thing,
      List<StaBagAttribute> location,
      List<StaBagAttribute> datastream,
      List<StaBagAttribute> observation,
      List<StaTarget> modelled) {
    public StaProperties {
      thing = List.copyOf(Objects.requireNonNull(thing, "thing"));
      location = List.copyOf(Objects.requireNonNull(location, "location"));
      datastream = List.copyOf(Objects.requireNonNull(datastream, "datastream"));
      observation = List.copyOf(Objects.requireNonNull(observation, "observation"));
      modelled = List.copyOf(Objects.requireNonNull(modelled, "modelled"));
      requireAtMostOneKey(thing, "thing");
      requireAtMostOneKey(location, "location");
      requireAtMostOneKey(datastream, "datastream");
      requireAtMostOneKey(observation, "observation");
      for (StaTarget target : modelled) {
        if (target.kind() != TargetKind.OPTIONAL) {
          throw new IllegalArgumentException("a modelled target is optional: " + target.path());
        }
      }
    }

    /** The bags alone, for a structure that models no class under a free field. */
    public StaProperties(
        List<StaBagAttribute> thing,
        List<StaBagAttribute> location,
        List<StaBagAttribute> datastream,
        List<StaBagAttribute> observation) {
      this(thing, location, datastream, observation, List.of());
    }

    /** The bag attributes of one entity; the FeatureOfInterest has none of its own. */
    List<StaBagAttribute> bagOf(StaEntity entity) {
      return switch (entity) {
        case THING -> thing;
        case LOCATION -> location;
        case DATASTREAM -> datastream;
        case OBSERVATION -> observation;
        case FEATURE_OF_INTEREST -> List.of();
      };
    }

    /** The modelled targets of one entity, in declaration order. */
    List<StaTarget> modelledOf(StaEntity entity) {
      return modelled.stream().filter(target -> target.entity() == entity).toList();
    }

    private static void requireAtMostOneKey(List<StaBagAttribute> bag, String entity) {
      if (bag.stream().filter(attr -> attr instanceof KeyAttribute).count() > 1) {
        throw new IllegalArgumentException("a " + entity + " properties bag has more than one key");
      }
    }

    /** The match-key attribute name of an entity's bag (at most one — the {@link KeyAttribute}). */
    private static List<String> keysOf(List<StaBagAttribute> bag) {
      return bag.stream()
          .filter(attr -> attr instanceof KeyAttribute)
          .map(StaBagAttribute::name)
          .toList();
    }

    public List<String> thingKeys() {
      return keysOf(thing);
    }

    public List<String> datastreamKeys() {
      return keysOf(datastream);
    }

    public List<String> observationKeys() {
      return keysOf(observation);
    }

    /** A Thing-shaped bag whose only attribute per entity is the named match key. */
    public static StaProperties ofKeys(List<String> thingKeys, List<String> datastreamKeys) {
      return new StaProperties(
          keyAttributes(thingKeys), List.of(), keyAttributes(datastreamKeys), List.of());
    }

    /** An Observation-shaped bag, for the {@code Observations} port. */
    public static StaProperties ofObservation(List<StaBagAttribute> observation) {
      return new StaProperties(List.of(), List.of(), List.of(), observation);
    }

    private static List<StaBagAttribute> keyAttributes(List<String> keys) {
      return keys.stream().map(key -> (StaBagAttribute) new KeyAttribute(key)).toList();
    }
  }

  /**
   * The halves of one compilation: the flat mapping, as RecordPath properties and as a mapping onto
   * the flat fields, and the entity plan (for the sink's find-or-create chain).
   *
   * @param flatMapping the mapping's rules, each retargeted to its flat field
   */
  public record FrostCompilation(
      List<UpdateRecordProperty> flatProperties,
      MappingConfig flatMapping,
      FrostPortPlan plan,
      ForkPlan fork) {
    public FrostCompilation {
      flatProperties = List.copyOf(flatProperties);
    }

    /**
     * The flat properties paired with the fan-out they were compiled against. Handing the two out
     * separately invites a caller to wrap the properties alone and lose the fork, which deploys a
     * flow that quietly does not fan out.
     */
    public CompiledMapping mapping() {
      return new CompiledMapping(flatProperties, fork);
    }
  }

  public FrostMappingCompiler(RecordPathCompiler recordPathCompiler) {
    this.recordPathCompiler = recordPathCompiler;
  }

  /**
   * Compiles the mapping.
   *
   * @param mapping the parsed mapping with record-anchored target paths
   * @param properties the target structure's per-entity {@code properties} bag (attributes + match
   *     key)
   * @return the flat properties and the entity plan
   * @throws FatalAdapterException if a target path is outside the catalog, a touched entity misses
   *     its match key or maps its create set partially, or a constant is {@code null}
   */
  public FrostCompilation compile(MappingConfig mapping, StaProperties properties, SinkPort port)
      throws FatalAdapterException {
    validateKeyNames(properties, port);
    Map<String, StaTarget> targetsByPath = targetsByPath(properties);
    MappingConfig normalizedMapping = rootAtPort(normalizeTargetPaths(mapping), port);
    validate(normalizedMapping, properties, targetsByPath, port);
    requirePortReferences(normalizedMapping, port);

    Map<String, String> flatKeyByPath = new LinkedHashMap<>();
    ForkPlan fork = ForkPlan.forMapping(normalizedMapping, false);
    List<UpdateRecordProperty> flatProperties = new ArrayList<>();
    Map<String, ValueNode> flatFields = new LinkedHashMap<>();
    int index = 0;
    for (Map.Entry<String, ValueNode> field : normalizedMapping.fields().entrySet()) {
      String flatKey = "sta_" + index + "_" + leafOf(field.getKey());
      flatKeyByPath.put(field.getKey(), flatKey);
      flatFields.put("$." + flatKey, field.getValue());
      index++;
    }

    // Every target is compiled into a flat sta_* field below, so no target keeps an array level:
    // the declared Locations[]/Datastreams[]/Observations[] selectors are entity-tier markers, not
    // arrays to preserve.
    for (Map.Entry<String, ValueNode> field : normalizedMapping.fields().entrySet()) {
      flatProperties.add(
          recordPathCompiler.compileField(
              "/" + flatKeyByPath.get(field.getKey()), field.getValue(), fork));
    }

    return new FrostCompilation(
        flatProperties,
        new MappingConfig(mapping.source(), null, flatFields),
        new FrostPortPlan(
            List.copyOf(flatKeyByPath.values()),
            renderPortBody(port, normalizedMapping, properties, flatKeyByPath, targetsByPath)),
        fork);
  }

  /**
   * The body of the selected port: the structure the processor writes for one record.
   *
   * <p>The generated graph rendered six bodies, one for each entity it wrote in its own request.
   * The processor writes the record in one request and decides find-or-create on the server, so the
   * port's structure is one document.
   */
  private String renderPortBody(
      SinkPort port,
      MappingConfig mapping,
      StaProperties properties,
      Map<String, String> flatKeyByPath,
      Map<String, StaTarget> targetsByPath)
      throws FatalAdapterException {
    return switch (port) {
      case THINGS -> {
        // The port writes the Thing and nothing else. Rendering the Thing alone would drop every
        // other field of the Mapping without an error, so such a Mapping is refused.
        if (touches(mapping, StaEntity.LOCATION) || touchesDatastreamTier(mapping)) {
          throw reject(
              "the Things port writes the Thing only; map Locations, Datastreams and"
                  + " measurements into the ThingTree port");
        }
        yield renderObject(
            entityTree(mapping, StaEntity.THING, properties, flatKeyByPath, targetsByPath));
      }
      case THING_TREE -> renderObject(portTree(mapping, properties, flatKeyByPath, targetsByPath));
      case DATASTREAM -> {
        yield renderObject(portDatastream(mapping, properties, flatKeyByPath, targetsByPath));
      }
      case OBSERVATIONS ->
          renderObject(portObservation(mapping, properties, flatKeyByPath, targetsByPath));
    };
  }

  /**
   * The measurement alone: the record is one Observation, and the references it carries in its
   * {@code parameters} bag name the Datastream it belongs to. The port resolves them; nothing here
   * writes a Thing or a Datastream.
   */
  private Map<String, Object> portObservation(
      MappingConfig mapping,
      StaProperties properties,
      Map<String, String> flatKeyByPath,
      Map<String, StaTarget> targetsByPath) {
    Map<String, Object> observation =
        entityTree(mapping, StaEntity.OBSERVATION, properties, flatKeyByPath, targetsByPath);
    if (touches(mapping, StaEntity.FEATURE_OF_INTEREST)) {
      observation.put(
          "FeatureOfInterest",
          entityTree(
              mapping, StaEntity.FEATURE_OF_INTEREST, properties, flatKeyByPath, targetsByPath));
    }
    return observation;
  }

  /** The full chain: the Thing with its Location, its Datastream and one measurement. */
  private Map<String, Object> portTree(
      MappingConfig mapping,
      StaProperties properties,
      Map<String, String> flatKeyByPath,
      Map<String, StaTarget> targetsByPath) {
    Map<String, Object> tree =
        entityTree(mapping, StaEntity.THING, properties, flatKeyByPath, targetsByPath);
    if (touches(mapping, StaEntity.LOCATION)) {
      tree.put(
          "Locations",
          List.of(
              entityTree(mapping, StaEntity.LOCATION, properties, flatKeyByPath, targetsByPath)));
    }
    if (!touchesDatastreamTier(mapping)) {
      return tree;
    }
    Map<String, Object> datastream =
        portDatastream(mapping, properties, flatKeyByPath, targetsByPath);
    tree.put("Datastreams", List.of(datastream));
    return tree;
  }

  /** Builds a Datastream and its optional Observation for either Datastream-capable port. */
  private Map<String, Object> portDatastream(
      MappingConfig mapping,
      StaProperties properties,
      Map<String, String> flatKeyByPath,
      Map<String, StaTarget> targetsByPath) {
    Map<String, Object> datastream =
        entityTree(mapping, StaEntity.DATASTREAM, properties, flatKeyByPath, targetsByPath);
    if (touches(mapping, StaEntity.OBSERVATION)) {
      Map<String, Object> observation =
          entityTree(mapping, StaEntity.OBSERVATION, properties, flatKeyByPath, targetsByPath);
      if (touches(mapping, StaEntity.FEATURE_OF_INTEREST)) {
        observation.put(
            "FeatureOfInterest",
            entityTree(
                mapping, StaEntity.FEATURE_OF_INTEREST, properties, flatKeyByPath, targetsByPath));
      }
      datastream.put("Observations", List.of(observation));
    }
    return datastream;
  }

  // ─── Mapping normalization ──────────────────────────────────────────────────

  /**
   * Rebases a mapping written against the port's own record root onto the catalog, which is rooted
   * at the Thing. The {@code Observations} and {@code Datastream} ports publish a record at their
   * own root, so their target paths must be rebased onto the Thing-rooted catalog. Everything after
   * this point — validation, the body tree, the template — sees one vocabulary.
   */
  private MappingConfig rootAtPort(MappingConfig mapping, SinkPort port)
      throws FatalAdapterException {
    if ("$".equals(port.rootPath())) {
      return mapping;
    }
    Map<String, ValueNode> rebased = new LinkedHashMap<>();
    for (Map.Entry<String, ValueNode> field : mapping.fields().entrySet()) {
      String path = field.getKey();
      if (!path.startsWith("$.")) {
        throw reject("a FROST mapping target path must start with '$.', got: '" + path + "'");
      }
      rebased.put(atPort(path, port), field.getValue());
    }
    return new MappingConfig(mapping.source(), mapping.target(), rebased);
  }

  /** A path the author wrote against the port's root, in the Thing-rooted catalog vocabulary. */
  private static String atPort(String path, SinkPort port) {
    return "$".equals(port.rootPath()) ? path : port.rootPath() + path.substring(1);
  }

  /** A target path as the mapping author wrote it — the inverse of {@link #rootAtPort}. */
  private static String display(String path, SinkPort port) {
    String root = port.rootPath();
    if ("$".equals(root) || !path.startsWith(root + ".")) {
      return path;
    }
    return "$" + path.substring(root.length());
  }

  /**
   * Model schemas commonly expose relationship edges in lower camel case (for example, {@code
   * datastreams} or {@code featureOfInterest}), while the SensorThings/FROST payload vocabulary
   * uses PascalCase navigation names ({@code Datastreams} and {@code FeatureOfInterest}). Normalize
   * only those edge labels before catalog validation so the mapping follows the model without
   * requiring model authors to know the FROST casing.
   */
  private MappingConfig normalizeTargetPaths(MappingConfig mapping) throws FatalAdapterException {
    Map<String, ValueNode> normalizedFields = new LinkedHashMap<>();
    for (Map.Entry<String, ValueNode> field : mapping.fields().entrySet()) {
      String normalizedPath = normalizeTargetPath(field.getKey());
      if (normalizedFields.putIfAbsent(normalizedPath, field.getValue()) != null) {
        throw reject(
            "multiple FROST mapping target paths resolve to the same target: '"
                + normalizedPath
                + "'");
      }
    }
    return new MappingConfig(mapping.source(), mapping.target(), normalizedFields);
  }

  private String normalizeTargetPath(String path) {
    StringBuilder normalized = new StringBuilder(path.length());
    int segmentStart = 0;
    boolean inPropertiesBag = false;
    for (int i = 0; i <= path.length(); i++) {
      if (i != path.length() && path.charAt(i) != '.') {
        continue;
      }
      String segment = path.substring(segmentStart, i);
      if (!inPropertiesBag && isEdgeSegment(segment)) {
        segment = normalizeEdgeSegment(segment);
      }
      if ("properties".equals(segment) || "parameters".equals(segment)) {
        // Inside a bag every segment is a tenant attribute name, never a navigation edge.
        inPropertiesBag = true;
      }
      if (!normalized.isEmpty()) {
        normalized.append('.');
      }
      normalized.append(segment);
      segmentStart = i + 1;
    }
    return normalized.toString();
  }

  /**
   * Maps model relationship labels to the canonical SensorThings navigation names. Models may
   * expose either the singular edge name (for example {@code datastream[]}) or the plural name
   * ({@code datastreams[]}); both refer to the same FROST collection.
   */
  private String normalizeEdgeSegment(String segment) {
    boolean array = segment.endsWith("[]");
    String name = array ? segment.substring(0, segment.length() - 2) : segment;
    String canonical =
        switch (name.toLowerCase(Locale.ROOT)) {
          case "location", "locations" -> "Locations";
          case "datastream", "datastreams" -> "Datastreams";
          case "observation", "observations" -> "Observations";
          case "sensor" -> "Sensor";
          case "observedproperty" -> "ObservedProperty";
          case "featureofinterest" -> "FeatureOfInterest";
          default -> Character.toUpperCase(name.charAt(0)) + name.substring(1);
        };
    return array ? canonical + "[]" : canonical;
  }

  private boolean isEdgeSegment(String segment) {
    return (segment.endsWith("[]") && segment.length() > 2)
        || "sensor".equals(segment)
        || "observedProperty".equals(segment)
        || "featureOfInterest".equals(segment);
  }

  // ─── Validation ─────────────────────────────────────────────────────────────

  private void validateKeyNames(StaProperties properties, SinkPort port)
      throws FatalAdapterException {
    // Attribute-name shape (safe identifier, not the reserved 'properties') is enforced at the
    // StaBagAttribute boundary; the only domain rule left is which entity must declare a key.
    Optional<String> missingKey =
        switch (port) {
          // A measurement needs no key of its own: without one the port appends it, which is what
          // a time series wants. A structure that declares one turns the append into an upsert.
          case OBSERVATIONS -> Optional.empty();
          case DATASTREAM ->
              properties.datastreamKeys().isEmpty()
                  ? Optional.of(
                      "the FROST Datastream structure declares no Datastream reference key")
                  : Optional.empty();
          case THINGS, THING_TREE ->
              properties.thingKeys().isEmpty()
                  ? Optional.of(
                      "the FROST target structure declares no match key on its Thing's properties"
                          + " class; mark an attribute under properties with the UML {id} flag or"
                          + " add a 'reference' attribute under properties")
                  : Optional.empty();
        };
    if (missingKey.isPresent()) {
      throw reject(missingKey.get());
    }
  }

  /**
   * The full targetable vocabulary: the fixed catalog paths plus one schema-derived target per bag
   * attribute of the Thing, the Location, the Datastream and the Observation ({@code KEY} for the
   * match key, {@code OPTIONAL} for the free attributes, each carrying its modelled JSON type).
   */
  private Map<String, StaTarget> targetsByPath(StaProperties properties) {
    Map<String, StaTarget> byPath = new LinkedHashMap<>();
    for (StaEntity entity : StaEntity.values()) {
      addTier(byPath, entity, properties);
    }
    return byPath;
  }

  /**
   * The targets of one entity: its schema-derived bag attributes first, then the fixed catalog
   * paths, then the attributes of the classes modelled under its free fields — a bag attribute
   * keeps its type, and neither the catalog nor a modelled class overwrites a path already there.
   */
  private void addTier(Map<String, StaTarget> byPath, StaEntity entity, StaProperties properties) {
    for (StaTarget target : bagTargets(entity, properties.bagOf(entity))) {
      byPath.put(target.path(), target);
    }
    for (StaTarget target : StaTargetCatalog.targetsOf(entity)) {
      byPath.putIfAbsent(target.path(), target);
    }
    for (StaTarget target : properties.modelledOf(entity)) {
      byPath.putIfAbsent(target.path(), target);
    }
  }

  /**
   * One {@code $.…properties.<name>} target per bag attribute — KEY for the match key, else
   * OPTIONAL.
   */
  private List<StaTarget> bagTargets(StaEntity entity, List<StaBagAttribute> bag) {
    return bag.stream()
        .map(attr ->
            new StaTarget(
                StaTargetCatalog.keyPath(entity, attr.name()),
                entity,
                attr.type(),
                attr instanceof KeyAttribute ? TargetKind.KEY : TargetKind.OPTIONAL))
        .toList();
  }

  private void validate(
      MappingConfig mapping,
      StaProperties properties,
      Map<String, StaTarget> targetsByPath,
      SinkPort port)
      throws FatalAdapterException {
    if (mapping.fields().isEmpty()) {
      throw reject(
          switch (port) {
            case OBSERVATIONS ->
                "a FROST mapping must map at least the measurement and its references";
            case DATASTREAM -> "a FROST mapping must map at least the Datastream's reference keys";
            case THINGS, THING_TREE -> "a FROST mapping must map at least the Thing's match key";
          });
    }
    validateFieldEntries(mapping, targetsByPath, port);

    PortRules rules =
        switch (port) {
          case OBSERVATIONS ->
              (measurement, bag, sinkPort) -> validateMeasurement(measurement, sinkPort);
          case DATASTREAM -> this::validateStandaloneDatastream;
          case THINGS, THING_TREE -> this::validateThingRooted;
        };
    rules.validate(mapping, properties, port);
  }

  /** The entity rules of one port. A switch selects them, so a new port must name its own. */
  @FunctionalInterface
  private interface PortRules {
    void validate(MappingConfig mapping, StaProperties properties, SinkPort port)
        throws FatalAdapterException;
  }

  /**
   * The Observations port writes the measurement and nothing else: the Thing and the Datastream are
   * resolved from the references the record carries, so neither has a create set here.
   */
  private void validateMeasurement(MappingConfig mapping, SinkPort port)
      throws FatalAdapterException {
    validateObservation(mapping, port);
    validateFeatureOfInterest(mapping, port);
  }

  private void validateStandaloneDatastream(
      MappingConfig mapping, StaProperties properties, SinkPort port) throws FatalAdapterException {
    requireKeys(mapping, properties.datastreamKeys(), StaEntity.DATASTREAM, port);
    validateDatastream(mapping, properties, port);
    validateObservation(mapping, port);
    validateFeatureOfInterest(mapping, port);
  }

  private void validateThingRooted(MappingConfig mapping, StaProperties properties, SinkPort port)
      throws FatalAdapterException {
    requireKeys(mapping, properties.thingKeys(), StaEntity.THING, port);
    requireCompleteCreateSet(mapping, StaEntity.THING, port);
    validateLocation(mapping, port);
    validateDatastream(mapping, properties, port);
    validateObservation(mapping, port);
    validateFeatureOfInterest(mapping, port);
  }

  private void validateFieldEntries(
      MappingConfig mapping, Map<String, StaTarget> targetsByPath, SinkPort port)
      throws FatalAdapterException {
    for (Map.Entry<String, ValueNode> field : mapping.fields().entrySet()) {
      if (!targetsByPath.containsKey(field.getKey())) {
        throw reject(
            "unsupported FROST mapping target path: '"
                + display(field.getKey(), port)
                + "'; supported paths are: "
                + supportedPaths(targetsByPath, port));
      }
      if (field.getValue() instanceof ConstNode constant && constant.value() == null) {
        // EvaluateJsonPath cannot distinguish a null constant from a missing value, and the
        // placeholder's null branch already covers "absent" — a null constant is a mis-configured
        // mapping, not a meaningful value.
        throw reject(
            "a FROST mapping does not accept a null constant; omit the target field instead");
      }
    }
  }

  private void validateLocation(MappingConfig mapping, SinkPort port) throws FatalAdapterException {
    if (!touches(mapping, StaEntity.LOCATION)) {
      return;
    }
    // A Location can be upserted through an already resolved Thing's navigation collection; the
    // Thing itself therefore need not be creatable. The Location set remains complete because a
    // navigation miss is handled by creating and linking it.
    requireCompleteCreateSet(mapping, StaEntity.LOCATION, port);
  }

  private void validateDatastream(MappingConfig mapping, StaProperties properties, SinkPort port)
      throws FatalAdapterException {
    if (!touchesDatastreamTier(mapping)) {
      return;
    }
    if (properties.datastreamKeys().isEmpty()) {
      throw reject(
          "the FROST target structure declares no match key on its Datastream's properties class;"
              + " mark an attribute under properties with the UML {id} flag or add a 'reference'"
              + " attribute under properties");
    }
    requireKeys(mapping, properties.datastreamKeys(), StaEntity.DATASTREAM, port);
    requireCompleteCreateSet(mapping, StaEntity.DATASTREAM, port);
  }

  private void validateObservation(MappingConfig mapping, SinkPort port)
      throws FatalAdapterException {
    if (!touches(mapping, StaEntity.OBSERVATION)) {
      return;
    }
    String resultPath = "$.Datastreams[].Observations[].result";
    if (!mapping.fields().containsKey(resultPath)) {
      throw reject("a mapped Observation must map " + display(resultPath, port));
    }
  }

  private void validateFeatureOfInterest(MappingConfig mapping, SinkPort port)
      throws FatalAdapterException {
    if (!touches(mapping, StaEntity.FEATURE_OF_INTEREST)) {
      return;
    }
    if (!touches(mapping, StaEntity.OBSERVATION)) {
      throw reject(
          "mapping a FeatureOfInterest requires a mapped Observation — the feature is deep-inserted"
              + " into the observation body");
    }
    requireCompleteCreateSet(mapping, StaEntity.FEATURE_OF_INTEREST, port);
    // FROST refuses a FeatureOfInterest without its feature, and the field is free in
    // SensorThings: it is mappable only when the structure models it, as a class or a geometry.
    String feature = StaEntity.FEATURE_OF_INTEREST.pathOf("feature");
    boolean mapsFeature =
        mapping.fields().keySet().stream()
            .anyMatch(path -> path.equals(feature) || path.startsWith(feature + "."));
    if (!mapsFeature) {
      throw reject(
          "a mapped FeatureOfInterest must map its feature — FROST refuses one without; model"
              + " feature in the target structure as a class or a geometry and map it, or map no"
              + " FeatureOfInterest and let FROST derive one from the Location of the Thing");
    }
  }

  /**
   * The paths the port cannot resolve a record without. The processor finds a Thing and a
   * Datastream by {@code properties.reference}, whatever match key the target structure declares,
   * so a Mapping that does not write it deploys a flow that refuses every record.
   */
  private void requirePortReferences(MappingConfig mapping, SinkPort port)
      throws FatalAdapterException {
    List<String> required = new ArrayList<>();
    for (String target : port.requiredTargets()) {
      required.add(atPort(target, port));
    }
    if (port == SinkPort.THING_TREE && touchesDatastreamTier(mapping)) {
      required.add(StaTargetCatalog.keyPath(StaEntity.DATASTREAM, "reference"));
    }
    String missing =
        required.stream()
            .filter(target -> !mapping.fields().containsKey(target))
            .map(target -> display(target, port))
            .collect(Collectors.joining(", "));
    if (!missing.isEmpty()) {
      throw reject(
          "a mapping into the "
              + port.label()
              + " port must map: "
              + missing
              + " — the port finds the entities of a record by those paths");
    }
  }

  /** Every match-key path of the entity must be mapped once the entity is touched at all. */
  private void requireKeys(
      MappingConfig mapping, List<String> keys, StaEntity entity, SinkPort port)
      throws FatalAdapterException {
    String missing =
        keys.stream()
            .map(key -> StaTargetCatalog.keyPath(entity, key))
            .filter(path -> !mapping.fields().containsKey(path))
            .map(path -> display(path, port))
            .collect(Collectors.joining(", "));
    if (!missing.isEmpty()) {
      throw reject(
          "a FROST mapping must map the "
              + entity.name().toLowerCase(Locale.ROOT)
              + " match key(s): "
              + missing);
    }
  }

  /**
   * The entity's create set is all-or-nothing: all present makes it creatable, none keeps it
   * lookup-only, anything in between is a mis-configured mapping.
   */
  private void requireCompleteCreateSet(MappingConfig mapping, StaEntity entity, SinkPort port)
      throws FatalAdapterException {
    List<StaTarget> createSet = createTargets(entity);
    long mapped = createSet.stream().filter(t -> mapping.fields().containsKey(t.path())).count();
    long createIntent =
        entity == StaEntity.DATASTREAM
            ? createSet.stream()
                .filter(target -> !isDatastreamNavigationTarget(target))
                .filter(target -> mapping.fields().containsKey(target.path()))
                .count()
            : mapped;
    if (createIntent != 0 && mapped != createSet.size()) {
      String missing =
          createSet.stream()
              .map(StaTarget::path)
              .filter(path -> !mapping.fields().containsKey(path))
              .map(path -> display(path, port))
              .collect(Collectors.joining(", "));
      throw reject(
          "a partially mapped "
              + entity.name().toLowerCase(Locale.ROOT)
              + " create set cannot be deployed; also map: "
              + missing
              + " (or map none of the create fields for lookup-only)");
    }
  }

  private List<StaTarget> createTargets(StaEntity entity) {
    return StaTargetCatalog.targetsOf(entity).stream()
        .filter(t -> t.kind() == TargetKind.CREATE)
        .toList();
  }

  /**
   * Whether the mapping writes the entity at all: any of its paths counts, a fixed one, a bag
   * attribute or an attribute of a modelled class. A Location reference alone still selects the
   * Location to write, and a modelled feature alone still belongs to its FeatureOfInterest.
   */
  private boolean touches(MappingConfig mapping, StaEntity entity) {
    return mapping.fields().keySet().stream().anyMatch(path -> entityOf(path) == entity);
  }

  /**
   * The entity a path belongs to: the one with the longest prefix of the path. Every mapped path is
   * a target of the vocabulary by the time this is asked, so the prefix decides it alone.
   */
  private static StaEntity entityOf(String path) {
    StaEntity owner = StaEntity.THING;
    for (StaEntity entity : StaEntity.values()) {
      boolean under = path.startsWith(entity.pathPrefix() + ".");
      if (under && entity.pathPrefix().length() > owner.pathPrefix().length()) {
        owner = entity;
      }
    }
    return owner;
  }

  /**
   * Whether the mapping reaches the datastream stage at all: either the datastream itself or an
   * observation is mapped (an observation always implies its datastream must be found first). A
   * FeatureOfInterest never widens this — it may only be mapped alongside an observation.
   */
  private boolean isDatastreamNavigationTarget(StaTarget target) {
    return target.path().contains(".Sensor.") || target.path().contains(".ObservedProperty.");
  }

  private boolean touchesDatastreamTier(MappingConfig mapping) {
    return touches(mapping, StaEntity.DATASTREAM) || touches(mapping, StaEntity.OBSERVATION);
  }

  /**
   * The vocabulary the message offers, written the way the author writes it. For the {@code
   * Observations} port that is the measurement's own tier alone; for the {@code Datastream} port it
   * is the Datastream and its nested entities. A Thing path belongs to another port.
   */
  private String supportedPaths(Map<String, StaTarget> targetsByPath, SinkPort port) {
    Predicate<StaTarget> offered =
        switch (port) {
          case OBSERVATIONS -> FrostMappingCompiler::isMeasurementTier;
          case DATASTREAM ->
              target -> target.entity() == StaEntity.DATASTREAM || isMeasurementTier(target);
          case THINGS, THING_TREE -> target -> true;
        };
    return targetsByPath.values().stream()
        .filter(offered)
        .map(target -> display(target.path(), port))
        .collect(Collectors.joining(", "));
  }

  private static boolean isMeasurementTier(StaTarget target) {
    return target.entity() == StaEntity.OBSERVATION
        || target.entity() == StaEntity.FEATURE_OF_INTEREST;
  }

  // ─── Body templates ─────────────────────────────────────────────────────────

  /**
   * The entity's body tree: fixed fields in catalog order, then the attributes of the classes
   * modelled under its free fields, then the mapped bag attributes (the match key — a created
   * entity must carry it, or the next message could never find it — plus any free attributes the
   * tenant mapped, in declaration order). Leaves are rendered placeholders; inner nodes are the
   * intermediate objects (unitOfMeasurement, Sensor, a modelled class, the bag).
   */
  private Map<String, Object> entityTree(
      MappingConfig mapping,
      StaEntity entity,
      StaProperties properties,
      Map<String, String> flatKeyByPath,
      Map<String, StaTarget> targetsByPath) {
    Map<String, Object> tree = new LinkedHashMap<>();
    List<StaTarget> targets = new ArrayList<>(StaTargetCatalog.targetsOf(entity));
    targets.addAll(properties.modelledOf(entity));
    for (StaTarget target : targets) {
      if (!mapping.fields().containsKey(target.path())) {
        continue;
      }
      String placeholder =
          placeholder(
              target, flatKeyByPath.get(target.path()), mapping.fields().get(target.path()));
      putAt(tree, target.relativePath().split("\\."), placeholder);
    }
    for (StaBagAttribute attr : properties.bagOf(entity)) {
      String path = StaTargetCatalog.keyPath(entity, attr.name());
      if (!mapping.fields().containsKey(path)) {
        continue;
      }
      // 'properties' on every entity but the Observation, which carries 'parameters' instead. A
      // class modelled inside the bag may have opened it already.
      putAt(
          tree,
          new String[] {StaTargetCatalog.bagOf(entity), attr.name()},
          placeholder(
              targetsByPath.get(path), flatKeyByPath.get(path), mapping.fields().get(path)));
    }
    return tree;
  }

  /** Puts a leaf under the given segments, opening every inner object it does not find. */
  @SuppressWarnings("unchecked")
  private static void putAt(Map<String, Object> tree, String[] segments, Object leaf) {
    Map<String, Object> node = tree;
    for (int i = 0; i < segments.length - 1; i++) {
      node = (Map<String, Object>) node.computeIfAbsent(segments[i], k -> new LinkedHashMap<>());
    }
    node.put(segments[segments.length - 1], leaf);
  }

  private String renderObject(Map<String, Object> tree) {
    StringBuilder object = new StringBuilder("{");
    boolean first = true;
    for (Map.Entry<String, Object> entry : tree.entrySet()) {
      if (!first) {
        object.append(',');
      }
      first = false;
      object.append('"').append(entry.getKey()).append("\":");
      object.append(renderValue(entry.getValue()));
    }
    return object.append('}').toString();
  }

  private String renderValue(Object value) {
    if (value instanceof Map<?, ?> nested) {
      @SuppressWarnings("unchecked")
      Map<String, Object> nestedTree = (Map<String, Object>) nested;
      return renderObject(nestedTree);
    }
    if (value instanceof List<?> elements) {
      return elements.stream().map(this::renderValue).collect(Collectors.joining(",", "[", "]"));
    }
    return String.valueOf(value);
  }

  /**
   * The EL placeholder for one mapped path. EvaluateJsonPath represents null/missing values as an
   * empty attribute, so non-string and optional placeholders fall back to a JSON {@code null} via
   * {@code isEmpty():ifElse(...)} — an unquoted empty value would be invalid JSON, and {@code null}
   * is the correct semantics (absent data is not an error). Required strings stay plain: an empty
   * string is valid JSON and the mapping's data-quality responsibility; an empty match-key value is
   * caught by the chain's key guard before any lookup. {@code RAW_JSON} embeds the flat value
   * verbatim (a GeoJSON object rendered as a string by the record chain).
   */
  private String placeholder(StaTarget target, String flatKey, ValueNode node) {
    if (target.type() == StaJsonType.RAW_JSON) {
      return "${" + flatKey + "}";
    }
    if (target.type() == StaJsonType.ANY && inferredUnquoted(node)) {
      return "${" + flatKey + ":isEmpty():ifElse('null', ${" + flatKey + "})}";
    }
    if (target.type() == StaJsonType.ANY
        && node instanceof CopyNode copy
        && copy.valueType() != null) {
      return typedCopyPlaceholder(flatKey, JSON_LITERAL_PATTERNS.get(copy.valueType()));
    }
    if (target.kind() != TargetKind.OPTIONAL) {
      return "\"${" + flatKey + ":escapeJson()}\"";
    }
    return "${"
        + flatKey
        + ":isEmpty():ifElse('null', ${"
        + flatKey
        + ":escapeJson():prepend('\"'):append('\"')})}";
  }

  /**
   * The placeholder of a copy that declares its JSON type. The attribute holds the value as text,
   * so the value is written without quotes only when it is a JSON literal of that type: a source
   * value that breaks its declared type (for example {@code "abc"} in a Number field) still gives
   * valid JSON, as a string. An empty value gives {@code null}.
   */
  private static String typedCopyPlaceholder(String flatKey, String pattern) {
    return "${"
        + flatKey
        + ":isEmpty():ifElse('null', ${"
        + flatKey
        + ":matches('"
        + pattern
        + "'):ifElse(${"
        + flatKey
        + "}, ${"
        + flatKey
        + ":escapeJson():prepend('\"'):append('\"')})})}";
  }

  /**
   * Whether an {@code any}-typed value serializes unquoted (JSON number/boolean): {@code
   * toInt}/{@code toFloat} coerce to a number, a constant carries its literal's JSON type;
   * everything else (copy/concat/toString/format/toDateTime/toDate/toUuid) renders as a string.
   */
  private boolean inferredUnquoted(ValueNode node) {
    if (node instanceof ConvertNode convert) {
      return switch (convert.op()) {
        case TO_INT, TO_FLOAT -> true;
        case TO_DATE_TIME, TO_DATE, FORMAT, TO_STRING, TO_UUID -> false;
      };
    }
    return node instanceof ConstNode constant
        && (constant.value() instanceof Number || constant.value() instanceof Boolean);
  }

  // ─── Helpers ────────────────────────────────────────────────────────────────

  /**
   * The path's last segment, reduced to {@code [a-z0-9_]} — readability only, the index in front
   * guarantees uniqueness.
   */
  private static String leafOf(String path) {
    String leaf =
        path.substring(path.lastIndexOf('.') + 1)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9_]", "");
    return leaf.length() > MAX_LEAF_LENGTH ? leaf.substring(0, MAX_LEAF_LENGTH) : leaf;
  }

  private static FatalAdapterException reject(String detail) {
    return new FatalAdapterException(AdapterErrorCode.NIFI_MAPPING_ERROR, detail);
  }
}
