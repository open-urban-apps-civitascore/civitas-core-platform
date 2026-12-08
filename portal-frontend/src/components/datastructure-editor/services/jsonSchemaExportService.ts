/**
 * JSON Schema Export Service
 *
 * Converts diagram data to a JSON Schema (draft 2020-12) document.
 *
 * Only relationship types in the supported release scope contribute to the
 * schema; any other type (including legacy edges in older models) carries no
 * semantics and is silently ignored — no mapping is invented for it. The scope
 * is deliberately small and grows over time — see containment.
 *
 * Diagram -> JSON Schema mapping:
 * - Each class becomes an object schema.
 * - Each attribute becomes a `properties` entry.
 * - Primitive types map to JSON Schema `type`/`format`. An attribute that allows more than one
 *   type maps to an `anyOf` with one such branch per type, a geometry branch with its `crs`.
 * - Geometry types map to a GeoJSON-style `$ref`.
 * - Multiplicity `*` / `n..*` becomes an `array` (with `minItems` when the
 *   lower bound is >= 1); required attributes (lower bound >= 1 or `isID`)
 *   are added to the class's `required` array.
 * - A `String` attribute's `format` (e.g. `uri`) is written as the `format` keyword.
 * - Keywords the editor does not edit, kept by the import in the attribute's meta, are written back
 *   unchanged (e.g. `x-core-ngsi-type`).
 * - Enumerations map to the `enum` keyword.
 * - Inheritance maps to `allOf: [{ $ref }, { ...own }]`.
 * - Composition maps to a `$ref` property on the container (an array `$ref`
 *   for many multiplicities).
 *
 * Output shape: a DataStructure — a JSON-Schema `$defs` library of its member
 * Elements with NO inline root shape. Every class is emitted under `$defs`. The
 * single root class — the `isRoot`-designated element or, absent a designation,
 * the one class not embedded by any structural or inheritance edge — is
 * designated by a top-level `$ref`, so clients that need a root-shaped schema
 * can still derive one. An element the root does not reach is still emitted
 * under `$defs`. When no unique root exists the export throws
 * {@link SchemaExportError} instead of guessing. An empty diagram exports a
 * library with no members and no root.
 *
 * The document carries no CORE URN: `$defs` members have no `$id`, and cross-references (and the
 * top-level `$ref`) are local `#/$defs/<key>` pointers. On save the backend stamps the Data
 * structure's URN, and Model Forge derives each member's Element URN from it and the member key,
 * rewriting the local pointers to those URNs.
 */

import { anyOfTypesOf, GEOMETRY_TYPES } from '../constants/attributeTypes'
import type { DatastructureDiagram } from '../types/diagram'
import type {
  Attribute,
  AttributeMeta,
  AttributeType,
  DatastructureElement,
  EnumerationElement,
  Relationship,
  SchemaKeywords,
} from '../types/elements'
import { hasAttributes } from '../types/elements'
import type { RootResolutionFailure } from './containment'
import {
  classifyStructuralEdge,
  collectParentIds,
  findRequiredSelfComposition,
  parseMultiplicity,
  resolveRootElement,
} from './containment'

const JSON_SCHEMA_DIALECT = 'https://json-schema.org/draft/2020-12/schema'
const BASE_MODEL_URI = 'http://civitas.org/model'

type JsonSchemaObject = Record<string, unknown>

/**
 * Maps primitive type names to JSON Schema type/format fragments.
 */
const PRIMITIVE_TYPE_MAP: Record<string, JsonSchemaObject> = {
  String: { type: 'string' },
  Uuid: { type: 'string', format: 'uuid' },
  Integer: { type: 'integer' },
  Number: { type: 'number' },
  Boolean: { type: 'boolean' },
  Date: { type: 'string', format: 'date' },
  DateTime: { type: 'string', format: 'date-time' },
}

/**
 * The keywords the editor derives from an attribute. Only the remaining keywords of a property are
 * kept in the attribute's meta, so a kept keyword never overrides a derived one.
 */
const EDITED_PROPERTY_KEYWORDS = [
  'type',
  '$ref',
  'crs',
  'default',
  'x-core-primaryKey',
  'items',
  'minItems',
  'maxItems',
]

/** The keywords the editor derives for the `items` schema of a many-valued attribute. */
const EDITED_ITEM_KEYWORDS = ['type', '$ref', 'crs']

/** The types whose JSON Schema `format` the editor derives: the format types and String. */
const FORMAT_TYPES = new Set(['String', 'Uuid', 'Date', 'DateTime'])

/**
 * The keywords the editor derives for an attribute of the given type, for the property itself or
 * for its `items`. A `format` of another type (e.g. `int32` on an integer) is not derived, so it is
 * kept. `hasAnyOf` says that this schema is the `anyOf` of an attribute with more than one type: the
 * editor then derives the `anyOf` and no `format`. Without it, an `anyOf` is kept: the import keeps an
 * `anyOf` that it cannot read as types.
 */
export const editedKeywordsFor = (type: AttributeType, isItems: boolean, hasAnyOf: boolean): ReadonlySet<string> => {
  const edited = isItems ? EDITED_ITEM_KEYWORDS : EDITED_PROPERTY_KEYWORDS
  if (hasAnyOf) return new Set([...edited, 'anyOf'])
  return new Set(typeof type === 'string' && FORMAT_TYPES.has(type) ? [...edited, 'format'] : edited)
}

/** The keywords of a schema that the editor does not derive, or undefined when there are none. */
export const keptKeywords = (
  schema: JsonSchemaObject,
  edited: ReadonlySet<string>,
): Record<string, unknown> | undefined => {
  const kept = Object.entries(schema).filter(([keyword]) => !edited.has(keyword))
  return kept.length > 0 ? Object.fromEntries(kept) : undefined
}

/** The keywords without a kept `anyOf` and without the kept type that the import put next to it. */
const withoutAnyOf = (keywords: SchemaKeywords | undefined): SchemaKeywords | undefined => {
  if (keywords?.anyOf === undefined) return keywords
  const { anyOf: _, type: _type, ...rest } = keywords
  return Object.keys(rest).length > 0 ? rest : undefined
}

/** The meta without a kept `anyOf`, for the property and for its items. */
export const withoutKeptAnyOf = (meta: AttributeMeta | undefined): AttributeMeta | undefined => {
  if (meta?.schemaKeywords?.anyOf === undefined && meta?.itemSchemaKeywords?.anyOf === undefined) return meta
  const { schemaKeywords, itemSchemaKeywords, ...rest } = meta
  const keptSchemaKeywords = withoutAnyOf(schemaKeywords)
  const keptItemSchemaKeywords = withoutAnyOf(itemSchemaKeywords)
  return {
    ...rest,
    ...(keptSchemaKeywords ? { schemaKeywords: keptSchemaKeywords } : {}),
    ...(keptItemSchemaKeywords ? { itemSchemaKeywords: keptItemSchemaKeywords } : {}),
  }
}

/** Adds the kept keywords to a derived schema; a derived keyword always wins. */
const withKeptKeywords = (
  schema: JsonSchemaObject,
  kept: Record<string, unknown> | undefined,
  edited: ReadonlySet<string>,
): void => {
  for (const [keyword, value] of Object.entries(kept ?? {})) {
    if (!edited.has(keyword) && !(keyword in schema)) schema[keyword] = value
  }
}

/**
 * A kept `anyOf` is an `anyOf` that the import could not read as types; the attribute is then a
 * String. A derived `"type": "string"` next to it would allow only the text values of the `anyOf`,
 * so a String without a format writes no type there. The schema is then never stricter than the
 * imported one. When the imported schema had a "string" type next to the `anyOf`, the import keeps
 * that type, and it stays, so the schema is not looser either.
 */
const dropTypeNextToKeptAnyOf = (attr: Attribute, valueSchema: JsonSchemaObject): void => {
  if (valueSchema.anyOf === undefined || anyOfTypesOf(attr) || attr.type !== 'String' || attr.format) return
  if (attr.meta?.schemaKeywords?.type !== undefined || attr.meta?.itemSchemaKeywords?.type !== undefined) return
  delete valueSchema.type
}

const GEOMETRY_TYPE_SET = new Set<string>(GEOMETRY_TYPES)

/**
 * GeoJSON reference base for geometry types.
 */
export const GEOJSON_REF_BASE = 'https://geojson.org/schema'

/** Lower-cases the first character, leaving the rest untouched. */
const lowerFirst = (value: string): string => value.charAt(0).toLowerCase() + value.slice(1)

/**
 * Sanitizes a name for use in URIs and `$defs` keys.
 */
export const sanitizeName = (name: string): string => {
  return name
    .toLowerCase()
    .replace(/[^a-z0-9]/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '')
}

/**
 * Converts a single attribute type into a JSON Schema fragment.
 * Class references are resolved via `$ref` into `$defs`.
 * For geometry types, an optional `crs` string is emitted as a sibling
 * property next to `$ref` (custom annotation, ignored by JSON Schema validators).
 */
const typeToSchema = (type: AttributeType, classDefKeyById: Map<string, string>, crs?: string): JsonSchemaObject => {
  // Class reference (TypeReference)
  if (typeof type !== 'string') {
    const defKey = classDefKeyById.get(type.id)
    if (defKey) return { $ref: `#/$defs/${defKey}` }
    // External reference without a known class def: keep its href if present
    return type.href ? { $ref: type.href } : { type: 'object' }
  }

  if (PRIMITIVE_TYPE_MAP[type]) return { ...PRIMITIVE_TYPE_MAP[type] }

  if (GEOMETRY_TYPE_SET.has(type)) {
    const schema: JsonSchemaObject = { $ref: `${GEOJSON_REF_BASE}/${type}.json` }
    if (crs) schema.crs = crs
    return schema
  }

  // Fallback for unknown named types
  return { type: 'string' }
}

/**
 * Converts an attribute into a JSON Schema property fragment, applying
 * multiplicity (arrays) and default values.
 * For geometry attributes, the CRS string from `attr.meta.gisInfo.crs` is
 * forwarded to `typeToSchema` and emitted as a sibling `crs` property.
 * `x-core-primaryKey` marks the primary key, only on a mandatory single-valued
 * attribute (an array or optional value cannot back one).
 */
const attributeToSchema = (attr: Attribute, classDefKeyById: Map<string, string>): JsonSchemaObject => {
  const crs = attr.meta?.gisInfo?.crs
  const anyOfTypes = anyOfTypesOf(attr)
  const hasAnyOf = anyOfTypes !== null
  const baseSchema = anyOfTypes
    ? { anyOf: anyOfTypes.map(type => typeToSchema(type, classDefKeyById, crs)) }
    : typeToSchema(attr.type, classDefKeyById, crs)
  if (!anyOfTypes && attr.type === 'String' && attr.format) baseSchema.format = attr.format
  const { lower, upper } = parseMultiplicity(attr.multiplicity)

  let schema: JsonSchemaObject
  const isMultivalued = upper > 1
  if (isMultivalued) {
    withKeptKeywords(baseSchema, attr.meta?.itemSchemaKeywords, editedKeywordsFor(attr.type, true, hasAnyOf))
    schema = { type: 'array', items: baseSchema }
    if (lower >= 1) schema.minItems = lower
    if (upper !== Infinity) schema.maxItems = upper
  } else {
    schema = baseSchema
    // A value that was many-valued when it was read keeps the keywords of its former items.
    withKeptKeywords(schema, attr.meta?.itemSchemaKeywords, editedKeywordsFor(attr.type, false, hasAnyOf))
  }
  withKeptKeywords(schema, attr.meta?.schemaKeywords, editedKeywordsFor(attr.type, false, hasAnyOf && !isMultivalued))
  dropTypeNextToKeptAnyOf(attr, baseSchema)

  if (attr.defaultValue !== undefined && attr.defaultValue !== '') {
    schema.default = attr.defaultValue
  }

  // Conceptual identity marker (engine-neutral): the UML "{id}" attribute is the entity's primary
  // key. Adapters interpret it technically (PostGIS PRIMARY KEY + UPSERT, FROST reference key, …);
  // the editor stays unaware of any concrete implementation. JSON Schema has no native PK keyword,
  // so the platform extension keyword 'x-core-primaryKey' carries it. Only a mandatory single value
  // can back a key, so an array- or optional-valued isId (e.g. an imported/edge-authored 0..1) is
  // not marked.
  if (attr.isId && canMultiplicityBePrimaryKey(attr.multiplicity)) {
    schema['x-core-primaryKey'] = true
  }

  return schema
}

/**
 * Determines whether an attribute is required. A valid primary-key {@code isId} is always required;
 * otherwise requiredness follows the multiplicity lower bound (so an optional single-valued isId,
 * which cannot be a key, stays optional).
 */
export const isAttributeRequired = (attr: Attribute): boolean => {
  if (attr.isId && canMultiplicityBePrimaryKey(attr.multiplicity)) return true
  return parseMultiplicity(attr.multiplicity).lower >= 1
}

/**
 * A primary key must be exactly one mandatory value: a many multiplicity is an array, and an
 * optional one (`0..1`) is nullable — neither can be (part of) a primary key.
 */
export const canMultiplicityBePrimaryKey = (multiplicity?: string): boolean => {
  const { lower, upper } = parseMultiplicity(multiplicity)
  return lower >= 1 && upper === 1
}

/**
 * Builds the object schema (properties/required) for a class-like element,
 * including associations originating from it and inheritance via allOf.
 */
const buildClassSchema = (
  element: DatastructureElement,
  diagram: DatastructureDiagram,
  classDefKeyById: Map<string, string>,
): JsonSchemaObject => {
  // Enumerations map to the `enum` keyword.
  if (element.type === 'enumeration') {
    const enumeration = element as EnumerationElement
    return {
      title: element.name,
      ...(element.documentation ? { description: element.documentation } : {}),
      enum: enumeration.literals.map(literal => literal.value ?? literal.name),
    }
  }

  const properties: JsonSchemaObject = {}
  const required: string[] = []

  if (hasAttributes(element)) {
    for (const attr of element.attributes) {
      properties[attr.name] = attributeToSchema(attr, classDefKeyById)
      if (isAttributeRequired(attr)) required.push(attr.name)
    }
  }

  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel) continue
    const containment = classifyStructuralEdge(rel)
    if (!containment || containment.containerId !== element.id) continue

    const partDefKey = classDefKeyById.get(containment.partId)
    if (!partDefKey) continue

    const partElement = (diagram.nodes ?? []).find(node => node.data?.element?.id === containment.partId)?.data?.element
    const propName =
      containment.role || (partElement ? lowerFirst(partElement.name) : '') || sanitizeName(partDefKey) || partDefKey
    const { lower, upper } = parseMultiplicity(containment.multiplicity)
    if (Object.hasOwn(properties, propName)) {
      throw new SchemaExportError({ code: 'duplicateProperty', className: element.name, propertyName: propName })
    }
    const ref: JsonSchemaObject = { $ref: `#/$defs/${partDefKey}` }

    if (upper > 1) {
      const arraySchema: JsonSchemaObject = { type: 'array', items: ref }
      if (lower >= 1) arraySchema.minItems = lower
      properties[propName] = arraySchema
    } else {
      properties[propName] = ref
    }

    if (lower >= 1) required.push(propName)
  }

  const ownSchema: JsonSchemaObject = {
    type: 'object',
    title: element.name,
    properties,
  }
  if (element.documentation) ownSchema.description = element.documentation
  if (required.length > 0) ownSchema.required = required

  const parentRefs: JsonSchemaObject[] = []
  for (const parentId of collectParentIds(diagram, element.id)) {
    const parentDefKey = classDefKeyById.get(parentId)
    if (parentDefKey) parentRefs.push({ $ref: `#/$defs/${parentDefKey}` })
  }

  if (parentRefs.length > 0) {
    return { allOf: [...parentRefs, ownSchema] }
  }

  return ownSchema
}

/**
 * Maps every element id to a stable, unique `$defs` key (name-based, `_n`-suffixed on collision).
 * The keys are embedded verbatim in `#/$defs/<key>` refs, which the platform resolvers match by
 * prefix-stripping rather than JSON-Pointer evaluation — so instead of `~0`/`~1`-escaping the refs
 * (which those resolvers would not unescape), pointer-special characters are kept out of the keys
 * themselves, making every emitted ref a valid JSON Pointer for standard tooling too.
 */
export const assignDefKeys = (elements: Pick<DatastructureElement, 'id' | 'name'>[]): Map<string, string> => {
  const defKeyById = new Map<string, string>()
  const usedKeys = new Set<string>()
  for (const element of elements) {
    const key = (element.name || 'Type').replace(/[~/]/g, '-')
    let candidate = key
    let suffix = 1
    while (usedKeys.has(candidate)) {
      candidate = `${key}_${suffix++}`
    }
    usedKeys.add(candidate)
    defKeyById.set(element.id, candidate)
  }
  return defKeyById
}

/**
 * The diagram cannot be exported as a schema: it has no unique root class, or a relation points
 * away from that root. Carries the typed {@link RootResolutionFailure} so callers can render a
 * precise, actionable message.
 */
export class SchemaExportError extends Error {
  constructor(readonly failure: RootResolutionFailure) {
    super(`diagram has no exportable root: ${failure.code}`)
    this.name = 'SchemaExportError'
  }
}

export const elementsOf = (diagram: DatastructureDiagram): DatastructureElement[] =>
  (diagram.nodes ?? []).map(node => node.data?.element).filter((e): e is DatastructureElement => !!e)

/**
 * Main export function - converts a DatastructureDiagram into a JSON Schema document.
 *
 * @throws SchemaExportError when the diagram has no unique root class, a relation points away
 *   from it, a class contains itself as a required part, or a class would get two properties with
 *   the same name — callers surface this as a validation message instead of persisting a guessed schema
 */
export const exportToJsonSchema = (diagram: DatastructureDiagram): JsonSchemaObject => {
  const elements = elementsOf(diagram)

  const classDefKeyById = assignDefKeys(elements)

  const sanitizedName = sanitizeName(diagram.name) || 'untitled'
  const id = `${BASE_MODEL_URI}/${sanitizedName}`

  const resolution = resolveRootElement(diagram)
  if (resolution.kind === 'invalid') throw new SchemaExportError(resolution.failure)
  const requiredSelfComposition = findRequiredSelfComposition(diagram)
  if (requiredSelfComposition) {
    throw new SchemaExportError({ code: 'requiredSelfComposition', name: requiredSelfComposition })
  }

  const schema: JsonSchemaObject = {
    $id: id,
    $schema: JSON_SCHEMA_DIALECT,
    title: diagram.name,
  }

  const defs = buildDefs(elements, diagram, classDefKeyById)
  if (Object.keys(defs).length > 0) schema.$defs = defs

  if (resolution.kind !== 'empty') {
    const rootDefKey = classDefKeyById.get(resolution.root.id)
    if (rootDefKey) schema.$ref = `#/$defs/${rootDefKey}`
  }
  return schema
}

const buildDefs = (
  elements: DatastructureElement[],
  diagram: DatastructureDiagram,
  classDefKeyById: Map<string, string>,
): JsonSchemaObject => {
  const defs: JsonSchemaObject = {}
  // Members are emitted WITHOUT a $id: a $id would re-base the subschema so a sibling's local
  // "#/$defs/<Name>" cross-reference no longer resolves during validation.
  for (const element of elements) {
    const defKey = classDefKeyById.get(element.id)
    if (!defKey) continue
    defs[defKey] = buildClassSchema(element, diagram, classDefKeyById)
  }
  return defs
}

// Avoid unused-variable lint for Relationship import used only in JSDoc-typed contexts.
export type { Relationship }
