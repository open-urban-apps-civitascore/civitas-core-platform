/**
 * JSON Schema Import Service
 *
 * Builds a diagram from a JSON Schema document — the reverse of
 * {@link exportToJsonSchema}, and its mirror rule for rule.
 *
 * The export invents no mapping for a construct it does not know. The import holds the same line:
 * it reads exactly the shapes the export writes and rejects anything else with the construct named,
 * rather than producing a diagram that means something the document did not say.
 *
 * JSON Schema -> diagram mapping:
 * - Each `$defs` member becomes a class; a member carrying `enum` becomes an enumeration.
 * - A scalar, geometry or external-`$ref` property becomes an attribute. An `anyOf` whose every
 *   branch is a primitive or a GeoJSON geometry type, in the shape the export writes, gives an
 *   attribute with more than one type. A `{"type":"null"}` branch is dropped and makes a single value
 *   optional. Any other `anyOf` (a branch with more keywords, an object, array or other `$ref` branch,
 *   geometries with different CRS) is kept unchanged as a keyword of a String attribute, so it
 *   survives the round trip; it is never rejected.
 * - A local `$ref` property becomes a composition, drawn from the part to the container (the
 *   container sits at the diamond end, which is the edge target).
 * - `array` gives the many multiplicity, `minItems`/`maxItems` its bounds, and membership in
 *   `required` the lower bound of a single value.
 * - `allOf: [{ $ref }, …, ownSchema]` gives one inheritance edge per parent reference.
 * - `x-core-primaryKey` gives `{id}`.
 * - The `format` of a string that no format type stands for (e.g. `uri`) gives the attribute's
 *   format.
 * - Every other keyword of an attribute (e.g. `x-core-ngsi-type`) is kept in its meta, so the
 *   export writes it back unchanged.
 * - The top-level `$ref` designates the root class.
 *
 * The document carries no layout: the export drops it, and a generated document never had one. The
 * import therefore places the classes itself, in rows by their distance from the root, so a chain
 * reads top to bottom. A caller merging into an open diagram passes an {@link ImportOptions.origin}
 * to keep the new classes clear of what is already there.
 */

import { isGeometryType } from '../constants/attributeTypes'
import { datastructureNodeFor } from '../constants/elementTemplates'
import type { DatastructureDiagram, DatastructureEdge, DatastructureNode } from '../types/diagram'
import type {
  Attribute,
  AttributeType,
  ClassElement,
  DatastructureElement,
  EnumerationElement,
  EnumLiteral,
  PrimitiveType,
  Relationship,
  ValueType,
} from '../types/elements'
import { editedKeywordsFor, GEOJSON_REF_BASE, keptKeywords } from './jsonSchemaExportService'
import { readModelStyles } from './modelStylesService'

type JsonSchemaObject = Record<string, unknown>

const DEFS_REF_PREFIX = '#/$defs/'

/** The column width and row height a placed class occupies, generous enough to stay readable. */
const COLUMN_WIDTH = 320
const ROW_HEIGHT = 260
const COLUMNS_PER_ROW = 4

/**
 * The primitive type a JSON Schema type and format stand for — the export's primitive map read
 * backwards. Null for a type the export never writes.
 */
const primitiveFor = (type: string, format: string | null): PrimitiveType | null => {
  if (type === 'integer') return 'Integer'
  if (type === 'number') return 'Number'
  if (type === 'boolean') return 'Boolean'
  if (type !== 'string') return null
  if (format === 'uuid') return 'Uuid'
  if (format === 'date') return 'Date'
  if (format === 'date-time') return 'DateTime'
  return 'String'
}

const GEOJSON_REF = new RegExp(`^${GEOJSON_REF_BASE}/([A-Za-z]+)\\.json$`)

export interface ImportOptions {
  /** Where the placed classes start. Defaults to the canvas origin. */
  origin?: { x: number; y: number }
}

/** The document cannot be read as a diagram. Carries the construct that stopped the import. */
export class SchemaImportError extends Error {
  constructor(
    message: string,
    readonly construct: string,
  ) {
    super(message)
    this.name = 'SchemaImportError'
  }
}

/** The classes and relations a document describes, ready to be merged into a diagram. */
export interface ImportedSchema {
  nodes: DatastructureNode[]
  edges: DatastructureEdge[]
  /** The class the document designates as its root, or null when it designates none. */
  rootElementId: string | null
  /** The `$defs` member key of each element, by element ID. */
  keyByElementId: Map<string, string>
}

/**
 * Reads a JSON Schema document into classes and relations.
 *
 * @throws SchemaImportError when the document holds a construct the export never writes
 */
export const importFromJsonSchema = (document: JsonSchemaObject, options: ImportOptions = {}): ImportedSchema => {
  const { defs, rootKey: normalizedRoot } = normalize(document)
  const byUrn = new Map<string, string>()
  const elementByKey = new Map<string, DatastructureElement>()

  // Pass one: a class for every member, so a reference can resolve to it.
  for (const [key, raw] of Object.entries(defs)) {
    const member = asObject(raw)
    if (!member) throw new SchemaImportError(`the member '${key}' is not an object`, key)
    elementByKey.set(key, emptyElement(key, member))
    const id = asString(member.$id)
    // The canonical form addresses a member by its Element URN instead of a local pointer.
    if (id) byUrn.set(id, key)
  }

  // Pass two: the members' own content, now that every reference target exists.
  const edges: DatastructureEdge[] = []
  for (const [key, raw] of Object.entries(defs)) {
    fillElement(elementByKey.get(key)!, asObject(raw)!, key, { defs, byUrn, elementByKey, edges })
  }

  const rootKey = rootKeyOf(document, byUrn) ?? normalizedRoot
  const rootElement = rootKey ? elementByKey.get(rootKey) : undefined
  if (rootElement) rootElement.isRoot = true

  const order = [...elementByKey.keys()]
  const positions = layout(order, rootKey, edges, elementByKey, options.origin ?? { x: 0, y: 0 })
  const nodes = order.map(key => datastructureNodeFor(elementByKey.get(key)!, positions.get(key)!))

  const keyByElementId = new Map([...elementByKey].map(([key, element]) => [element.id, key]))

  return { nodes, edges, rootElementId: rootElement?.id ?? null, keyByElementId }
}

/**
 * Reads a document into a whole diagram. Saved positions from `styles` replace the automatic layout.
 */
export const diagramFromJsonSchema = (
  document: JsonSchemaObject,
  name?: string,
  styles?: unknown,
): DatastructureDiagram => {
  const { nodes, edges, keyByElementId } = importFromJsonSchema(document)
  const { positionByKey } = readModelStyles(styles)
  const placedNodes = nodes.map(node => {
    const key = keyByElementId.get(node.id)
    const position = key === undefined ? undefined : positionByKey.get(key)
    return position ? { ...node, position } : node
  })
  return {
    id: crypto.randomUUID(),
    name: name ?? asString(document.title) ?? 'Imported',
    nodes: placedNodes,
    edges,
    lastModified: new Date(),
    isDirty: false,
  }
}

interface ImportContext {
  defs: JsonSchemaObject
  byUrn: Map<string, string>
  elementByKey: Map<string, DatastructureElement>
  edges: DatastructureEdge[]
}

/** The shell of a member: its kind and its name, without content a reference could not resolve. */
const emptyElement = (key: string, member: JsonSchemaObject): DatastructureElement => {
  const name = asString(member.title) ?? key
  const id = crypto.randomUUID()
  if (Array.isArray(member.enum)) {
    return { id, name, type: 'enumeration', literals: [] } satisfies EnumerationElement
  }
  return { id, name, type: 'class', attributes: [], operations: [] } satisfies ClassElement
}

const fillElement = (
  element: DatastructureElement,
  member: JsonSchemaObject,
  key: string,
  context: ImportContext,
): void => {
  if (element.type === 'enumeration') {
    element.literals = (member.enum as unknown[]).map(literalOf)
    const enumerationDocumentation = asString(member.description)
    if (enumerationDocumentation) element.documentation = enumerationDocumentation
    return
  }

  // Inheritance and the member's own shape arrive together: allOf holds one reference per parent
  // and, last, the shape itself.
  const own = ownShapeOf(member, element, key, context)
  const documentation = asString(own.description)
  if (documentation) element.documentation = documentation

  const required = new Set((Array.isArray(own.required) ? own.required : []).filter(isString))
  for (const [propertyName, rawProperty] of Object.entries(asObject(own.properties) ?? {})) {
    const property = asObject(rawProperty)
    if (!property) throw new SchemaImportError(`the property '${propertyName}' is not an object`, propertyName)
    readProperty(element as ClassElement, propertyName, property, required.has(propertyName), context)
  }
}

/** The member's own object shape, adding an inheritance edge for every parent reference. */
const ownShapeOf = (
  member: JsonSchemaObject,
  element: DatastructureElement,
  key: string,
  context: ImportContext,
): JsonSchemaObject => {
  if (!Array.isArray(member.allOf)) return member

  let own: JsonSchemaObject | null = null
  for (const rawBranch of member.allOf) {
    const branch = asObject(rawBranch)
    if (!branch) throw new SchemaImportError(`a branch of '${key}' is not an object`, 'allOf')
    const parentKey = refKey(asString(branch.$ref), context.byUrn)
    if (parentKey) {
      const parent = context.elementByKey.get(parentKey)
      if (!parent) throw new SchemaImportError(`'${key}' inherits from the unknown '${parentKey}'`, '$ref')
      context.edges.push(edge('inheritance', element.id, parent.id))
      continue
    }
    if (branch.$ref) throw new SchemaImportError(`'${key}' inherits from outside the document`, '$ref')
    own = branch
  }
  return own ?? {}
}

/** One property: a composition when it references a member of the document, an attribute otherwise. */
const readProperty = (
  element: ClassElement,
  propertyName: string,
  property: JsonSchemaObject,
  required: boolean,
  context: ImportContext,
): void => {
  const { items, isMany, lower, upper } = collectionOf(property, required, propertyName)
  const partKey = refKey(asString(items.$ref), context.byUrn)
  if (partKey) {
    const part = context.elementByKey.get(partKey)
    if (!part) throw new SchemaImportError(`'${propertyName}' references the unknown '${partKey}'`, '$ref')
    context.edges.push(composition(part, element, propertyName, multiplicity(lower, upper)))
    return
  }
  const types = typesOf(items)
  // A null branch allows no value, which the editor expresses as an optional single value.
  const lowerBound = types.isNullable && !isMany ? 0 : lower
  element.attributes.push(attribute(propertyName, items, types, multiplicity(lowerBound, upper), isMany, property))
}

/** Unwraps an array property into its item schema and its bounds. */
const collectionOf = (
  property: JsonSchemaObject,
  required: boolean,
  propertyName: string,
): { items: JsonSchemaObject; isMany: boolean; lower: number; upper: number } => {
  if (asString(property.type) !== 'array') {
    return { items: property, isMany: false, lower: required ? 1 : 0, upper: 1 }
  }
  const items = asObject(property.items)
  if (!items) throw new SchemaImportError(`the array '${propertyName}' declares no items`, 'items')
  const lower = asNumber(property.minItems) ?? 0
  const upper = asNumber(property.maxItems) ?? Infinity
  return { items, isMany: true, lower, upper }
}

const attribute = (
  name: string,
  items: JsonSchemaObject,
  types: AttributeTypes,
  multiplicityText: string,
  isMany: boolean,
  property: JsonSchemaObject,
): Attribute => {
  const attr: Attribute = {
    id: crypto.randomUUID(),
    name,
    multiplicity: multiplicityText,
    type: types.type ?? typeOf(items, name),
    ...(types.additionalTypes ? { additionalTypes: types.additionalTypes } : {}),
  }
  const hasAnyOf = attr.additionalTypes !== undefined
  // The export writes no format next to an anyOf, so such a format stays a kept keyword.
  const format = asString(items.format)
  if (format && attr.type === 'String' && !hasAnyOf) attr.format = format
  const crs = asString(items.crs) ?? types.crs
  // An anyOf that reads as one type (one type and null, or one type two times) is not kept: the type
  // and the multiplicity say the same, and a kept anyOf would give the backend more than one type.
  const isAnyOfRead = types.type !== undefined
  const editedFor = (isItems: boolean, isValueSchema: boolean): ReadonlySet<string> => {
    const edited = editedKeywordsFor(attr.type, isItems, hasAnyOf && isValueSchema)
    return isAnyOfRead && isValueSchema ? new Set([...edited, 'anyOf']) : edited
  }
  const schemaKeywords = withKeptStringType(
    keptKeywords(property, editedFor(false, !isMany)),
    isMany ? null : items,
    isAnyOfRead,
  )
  const itemSchemaKeywords = isMany
    ? withKeptStringType(keptKeywords(items, editedFor(true, true)), items, isAnyOfRead)
    : undefined
  if (crs || schemaKeywords || itemSchemaKeywords) {
    attr.meta = {
      ...(crs ? { gisInfo: { crs } } : {}),
      ...(schemaKeywords ? { schemaKeywords } : {}),
      ...(itemSchemaKeywords ? { itemSchemaKeywords } : {}),
    }
  }
  const defaultValue = property.default
  if (defaultValue !== undefined) attr.defaultValue = String(defaultValue)
  // Only a mandatory single value can back a key, which is the same rule the export applies.
  if (items['x-core-primaryKey'] === true && !isMany) attr.isId = true
  return attr
}

/**
 * The kept keywords plus a `"type": "string"` that stands next to a kept `anyOf` in the value schema.
 * The export writes no type next to a kept `anyOf` unless it is kept, so the re-exported schema is
 * not looser than the imported one.
 */
const withKeptStringType = (
  kept: Record<string, unknown> | undefined,
  valueSchema: JsonSchemaObject | null,
  isAnyOfRead: boolean,
): Record<string, unknown> | undefined => {
  if (!valueSchema || isAnyOfRead || kept?.anyOf === undefined || valueSchema.type !== 'string') return kept
  return { ...kept, type: 'string' }
}

/**
 * What an `anyOf` says about the type of an attribute. `type` is undefined when the schema has no
 * `anyOf` the editor can read; the attribute then takes its type from `type`/`$ref`, and the `anyOf`
 * stays a kept keyword.
 */
interface AttributeTypes {
  type?: ValueType
  additionalTypes?: ValueType[]
  /** The CRS of the geometry branches. */
  crs?: string
  /** The `anyOf` has a `{"type":"null"}` branch. */
  isNullable: boolean
}

const NOT_READ: AttributeTypes = { isNullable: false }

/** The keywords of an `anyOf` branch that the export writes. A branch with others is not read. */
const BRANCH_KEYWORDS = new Set(['type', 'format', '$ref', 'crs'])

/** The formats that the export writes for a String branch; another format is not read. */
const BRANCH_FORMATS = new Set(['uuid', 'date', 'date-time'])

/**
 * The type of an attribute and its additional types when its schema is an `anyOf` of primitive and
 * geometry types in the shape the export writes — the export's anyOf read backwards. A null branch
 * is dropped. Any other `anyOf` is not read, so that it is kept unchanged.
 */
const typesOf = (schema: JsonSchemaObject): AttributeTypes => {
  if (!Array.isArray(schema.anyOf)) return NOT_READ
  const branches = schema.anyOf.map(asObject)
  const valueBranches = branches.filter(branch => !isNullBranch(branch))
  const isNullable = valueBranches.length < branches.length
  const types = valueBranches.map(branchType)
  if (types.length === 0 || !types.every(type => type !== null)) return NOT_READ
  const crs = geometryCrsOf(valueBranches)
  if (crs === null) return NOT_READ
  const [type, ...additionalTypes] = [...new Set(types)]
  return {
    type,
    ...(additionalTypes.length > 0 ? { additionalTypes } : {}),
    ...(crs ? { crs } : {}),
    isNullable,
  }
}

const isNullBranch = (branch: JsonSchemaObject | null): boolean =>
  branch !== null && Object.keys(branch).length === 1 && branch.type === 'null'

/** The type of an `anyOf` branch in the shape the export writes, or null for any other branch. */
const branchType = (branch: JsonSchemaObject | null): ValueType | null => {
  if (!branch || !Object.keys(branch).every(keyword => BRANCH_KEYWORDS.has(keyword))) return null
  const ref = asString(branch.$ref)
  if (ref) {
    if (branch.type !== undefined || branch.format !== undefined) return null
    const geometry = GEOJSON_REF.exec(ref)?.[1]
    return geometry && isGeometryType(geometry) ? geometry : null
  }
  if (branch.crs !== undefined) return null
  const type = asString(branch.type)
  const format = asString(branch.format)
  if (!type || (format !== null && (type !== 'string' || !BRANCH_FORMATS.has(format)))) return null
  return primitiveFor(type, format)
}

/**
 * The one CRS of the geometry branches: undefined when no branch names one, null when the branches
 * name different ones. The editor has one CRS per attribute.
 */
const geometryCrsOf = (branches: (JsonSchemaObject | null)[]): string | undefined | null => {
  const crsValues = new Set(branches.map(branch => (branch ? asString(branch.crs) : null)).filter(isString))
  if (crsValues.size > 1) return null
  return crsValues.values().next().value
}

const typeOf = (schema: JsonSchemaObject, propertyName: string): AttributeType => {
  const ref = asString(schema.$ref)
  if (ref) {
    const geometry = GEOJSON_REF.exec(ref)
    if (geometry) return geometry[1] as AttributeType
    // A reference the document does not resolve is an external type; the export keeps its href.
    return { id: crypto.randomUUID(), name: lastSegment(ref), isExternal: true, href: ref }
  }

  const type = asString(schema.type)
  // An empty schema says "any value". An inline object is a free value too: an object that declares
  // properties was lifted into the library before the walk. The editor has no type for either, so both
  // read as text — the same degradation the mapping editor applies to them. A re-export writes a
  // string in their place.
  if (!type || type === 'object') return 'String'
  const primitive = primitiveFor(type, asString(schema.format))
  if (!primitive) {
    throw new SchemaImportError(`the property '${propertyName}' has the unsupported type '${type}'`, type)
  }
  return primitive
}

const literalOf = (value: unknown): EnumLiteral => ({
  id: crypto.randomUUID(),
  name: String(value),
  value: value as string | number,
})

/**
 * The composition edge for a part inside a container. It runs from the part to the container,
 * because the container sits at the diamond end. The role is set only where the property name is
 * not what the export would derive from the part's name, so a diagram stays free of roles that
 * repeat the class.
 */
const composition = (
  part: DatastructureElement,
  container: ClassElement,
  propertyName: string,
  multiplicityText: string,
): DatastructureEdge => {
  const relationship: Relationship = {
    id: crypto.randomUUID(),
    type: 'composition',
    source: part.id,
    target: container.id,
    sourceMultiplicity: multiplicityText,
  }
  if (propertyName !== lowerFirst(part.name)) relationship.sourceRole = propertyName
  return {
    id: relationship.id,
    source: part.id,
    target: container.id,
    type: 'composition',
    data: { relationship },
  }
}

const edge = (type: 'inheritance', source: string, target: string): DatastructureEdge => {
  const relationship: Relationship = { id: crypto.randomUUID(), type, source, target }
  return { id: relationship.id, source, target, type, data: { relationship } }
}

const multiplicity = (lower: number, upper: number): string => {
  if (upper === Infinity) return lower >= 1 ? `${lower}..*` : '*'
  return `${lower}..${upper}`
}

/**
 * Places the classes in rows by their distance from the root, so a chain reads top to bottom. A
 * class the root does not reach lands in the rows below, in the order the document lists it.
 */
const layout = (
  order: string[],
  rootKey: string | null,
  edges: DatastructureEdge[],
  elementByKey: Map<string, DatastructureElement>,
  origin: { x: number; y: number },
): Map<string, { x: number; y: number }> => {
  const keyById = new Map([...elementByKey].map(([key, element]) => [element.id, key]))
  const parts = new Map<string, string[]>()
  for (const candidate of edges) {
    // A composition runs from the part to its container, so the container's row comes first.
    const containerKey = keyById.get(candidate.target)
    const partKey = keyById.get(candidate.source)
    if (candidate.type !== 'composition' || !containerKey || !partKey) continue
    parts.set(containerKey, [...(parts.get(containerKey) ?? []), partKey])
  }

  const rows: string[][] = []
  const placed = new Set<string>()
  let current = rootKey && elementByKey.has(rootKey) ? [rootKey] : []
  while (current.length > 0) {
    rows.push(current)
    current.forEach(key => placed.add(key))
    current = current
      .flatMap(key => parts.get(key) ?? [])
      .filter(key => !placed.has(key))
      .filter((key, index, all) => all.indexOf(key) === index)
  }
  const rest = order.filter(key => !placed.has(key))
  for (let index = 0; index < rest.length; index += COLUMNS_PER_ROW) {
    rows.push(rest.slice(index, index + COLUMNS_PER_ROW))
  }

  const positions = new Map<string, { x: number; y: number }>()
  rows.forEach((row, rowIndex) => {
    row.forEach((key, columnIndex) => {
      positions.set(key, {
        x: origin.x + columnIndex * COLUMN_WIDTH,
        y: origin.y + rowIndex * ROW_HEIGHT,
      })
    })
  })
  return positions
}

/**
 * The document's classes, in the one shape the reader works on: a `$defs` library.
 *
 * The editor writes that shape, but it is not the only one stored. A model that came in over the
 * API, or that a Data source generated, often carries its record at the document root and its
 * nested classes inline. Both say the same thing, so the inline ones are lifted into the library
 * under `<Parent><Property>` and replaced by a reference — the form the editor writes back on the
 * next save.
 */
const normalize = (document: JsonSchemaObject): { defs: JsonSchemaObject; rootKey: string | null } => {
  const defs: JsonSchemaObject = { ...(asObject(document.$defs) ?? {}) }

  // A document that designates its record — by a top-level `$ref` or a wrapper — already has its
  // classes in the library.
  // The wrapper may name its member by the member's URN, so the URNs must be known first.
  const byUrn = memberUrns(defs)
  const designated = rootKeyOf(document, byUrn)
  let rootKey = designated ?? servedRootKey(document, defs, byUrn)

  if (!rootKey && asObject(document.properties)) {
    rootKey = uniqueKey(defs, asString(document.title) ?? 'Record')
    defs[rootKey] = {
      type: 'object',
      title: asString(document.title) ?? rootKey,
      ...(asString(document.description) ? { description: document.description } : {}),
      properties: document.properties,
      ...(Array.isArray(document.required) ? { required: document.required } : {}),
    }
  }

  for (const key of Object.keys(defs)) {
    const member = asObject(defs[key])
    if (member) defs[key] = liftInlineObjects(member, key, defs, byUrn)
  }
  return { defs, rootKey }
}

/** The member key of every member that carries an Element URN. */
const memberUrns = (defs: JsonSchemaObject): Map<string, string> => {
  const byUrn = new Map<string, string>()
  for (const [key, raw] of Object.entries(defs)) {
    const id = asString(asObject(raw)?.$id)
    if (id) byUrn.set(id, key)
  }
  return byUrn
}

/** Replaces inline objects by references: to the member with the same `$id`, else to a lifted class. */
const liftInlineObjects = (
  member: JsonSchemaObject,
  owner: string,
  defs: JsonSchemaObject,
  byUrn: Map<string, string>,
): JsonSchemaObject => {
  if (Array.isArray(member.allOf)) {
    // A class that inherits keeps its own shape in a branch, and that branch is what the reader
    // reads. The parent references stay as they are.
    return {
      ...member,
      allOf: member.allOf.map(raw => {
        const branch = asObject(raw)
        if (!branch || branch.$ref) return raw
        const memberKey = memberKeyOf(branch, byUrn)
        return memberKey ? { $ref: DEFS_REF_PREFIX + memberKey } : liftInlineObjects(branch, owner, defs, byUrn)
      }),
    }
  }
  const properties = asObject(member.properties)
  if (!properties) return member

  const lifted: JsonSchemaObject = {}
  for (const [name, raw] of Object.entries(properties)) {
    const property = asObject(raw)
    if (!property) {
      lifted[name] = raw
      continue
    }
    const items = asString(property.type) === 'array' ? asObject(property.items) : null
    const shape = items ?? property
    const memberKey = memberKeyOf(shape, byUrn)
    if (memberKey) {
      const reference = { $ref: DEFS_REF_PREFIX + memberKey }
      lifted[name] = items ? { ...property, items: reference } : reference
      continue
    }
    if (!asObject(shape.properties)) {
      lifted[name] = raw
      continue
    }

    const key = uniqueKey(defs, owner + pascal(name))
    defs[key] = liftInlineObjects({ title: key, ...shape }, key, defs, byUrn)
    lifted[name] = items ? { ...property, items: { $ref: DEFS_REF_PREFIX + key } } : { $ref: DEFS_REF_PREFIX + key }
  }
  return { ...member, properties: lifted }
}

// The served model holds the root as a copy at the document level.
const copiedRootKeys = (document: JsonSchemaObject, defs: JsonSchemaObject, byUrn: Map<string, string>): string[] => {
  if (!asObject(document.properties) && !Array.isArray(document.allOf)) return []
  const copy = contentOf(document, byUrn)
  return Object.keys(defs).filter(key => {
    const member = asObject(defs[key])
    return member && !Array.isArray(member.enum) && isDeepEqual(contentOf(member, byUrn), copy)
  })
}

const servedRootKey = (
  document: JsonSchemaObject,
  defs: JsonSchemaObject,
  byUrn: Map<string, string>,
): string | null => {
  const referenced = referencedKeys(defs, byUrn)
  return copiedRootKeys(document, defs, byUrn).find(key => !referenced.has(key)) ?? null
}

const referencedKeys = (defs: JsonSchemaObject, byUrn: Map<string, string>): Set<string> => {
  const keys = new Set<string>()
  const visit = (value: unknown, owner: string): void => {
    if (Array.isArray(value)) return value.forEach(item => visit(item, owner))
    const schema = asObject(value)
    if (!schema) return
    const key = memberKeyOf(schema, byUrn) ?? refKey(asString(schema.$ref), byUrn)
    if (key && key !== owner) keys.add(key)
    Object.values(schema).forEach(child => visit(child, owner))
  }
  for (const [owner, member] of Object.entries(defs)) {
    Object.values(asObject(member) ?? {}).forEach(child => visit(child, owner))
  }
  return keys
}

const contentOf = (schema: JsonSchemaObject, byUrn: Map<string, string>): unknown =>
  asReferences(
    { properties: schema.properties ?? {}, required: schema.required ?? [], allOf: schema.allOf ?? [] },
    byUrn,
  )

const asReferences = (value: unknown, byUrn: Map<string, string>): unknown => {
  if (Array.isArray(value)) return value.map(item => asReferences(item, byUrn))
  const schema = asObject(value)
  if (!schema) return value
  const key = memberKeyOf(schema, byUrn) ?? refKey(asString(schema.$ref), byUrn)
  if (key) return { $ref: DEFS_REF_PREFIX + key }
  return Object.fromEntries(Object.entries(schema).map(([name, child]) => [name, asReferences(child, byUrn)]))
}

const isDeepEqual = (left: unknown, right: unknown): boolean => {
  if (Array.isArray(left) || Array.isArray(right)) {
    return (
      Array.isArray(left) &&
      Array.isArray(right) &&
      left.length === right.length &&
      left.every((item, index) => isDeepEqual(item, right[index]))
    )
  }
  const leftObject = asObject(left)
  const rightObject = asObject(right)
  if (!leftObject || !rightObject) return left === right
  const keys = Object.keys(leftObject)
  return (
    keys.length === Object.keys(rightObject).length &&
    keys.every(key => key in rightObject && isDeepEqual(leftObject[key], rightObject[key]))
  )
}

/** A key the library does not hold yet; the suffix follows the one the export uses. */
const uniqueKey = (defs: JsonSchemaObject, wanted: string): string => {
  let candidate = wanted
  let suffix = 1
  while (candidate in defs) {
    candidate = `${wanted}_${suffix++}`
  }
  return candidate
}

const pascal = (name: string): string =>
  name
    .split(/[^A-Za-z0-9]+/)
    .filter(Boolean)
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join('')

/**
 * The member the document designates as its record.
 *
 * <p>Two forms say it, and both are in use: a bare top-level `$ref`, which {@link
 * exportToJsonSchema} writes, and a wrapper root — one property holding nothing but a reference —
 * which a generated structure carries. The platform's own readers resolve both, so the import
 * does too.
 */
/** The `$defs` key of the document's root class: the one it designates, else the one its root copies. */
export const rootClassKeyOf = (document: JsonSchemaObject): string | null => {
  const defs = asObject(document.$defs) ?? {}
  const byUrn = memberUrns(defs)
  const copies = copiedRootKeys(document, defs, byUrn)
  const onlyCopy = copies.length === 1 ? copies[0] : null
  const key = rootKeyOf(document, byUrn) ?? servedRootKey(document, defs, byUrn) ?? onlyCopy
  return key && asObject(defs[key]) ? key : null
}

const rootKeyOf = (document: JsonSchemaObject, byUrn: Map<string, string>): string | null => {
  const direct = refKey(asString(document.$ref), byUrn)
  if (direct) return direct

  const properties = asObject(document.properties)
  const entries = properties ? Object.values(properties) : []
  if (entries.length !== 1) return null
  const only = asObject(entries[0])
  // A bare reference and nothing beside it: a property with siblings is a field, not a wrapper.
  if (!only || Object.keys(only).length !== 1) return null
  return refKey(asString(only.$ref), byUrn)
}

/** The member key a reference points at: a local pointer, or an Element URN in the canonical form. */
const refKey = (ref: string | null, byUrn: Map<string, string>): string | null => {
  if (!ref) return null
  if (ref.startsWith(DEFS_REF_PREFIX)) return ref.slice(DEFS_REF_PREFIX.length)
  return byUrn.get(ref) ?? null
}

const memberKeyOf = (schema: JsonSchemaObject, byUrn: Map<string, string>): string | null => {
  const id = asString(schema.$id)
  return id ? (byUrn.get(id) ?? null) : null
}

const lastSegment = (ref: string): string => ref.split(/[/:]/).pop() || ref

const lowerFirst = (value: string): string => value.charAt(0).toLowerCase() + value.slice(1)

const isString = (value: unknown): value is string => typeof value === 'string'

const asString = (value: unknown): string | null => (typeof value === 'string' ? value : null)

const asNumber = (value: unknown): number | null => (typeof value === 'number' ? value : null)

const asObject = (value: unknown): JsonSchemaObject | null =>
  typeof value === 'object' && value !== null && !Array.isArray(value) ? (value as JsonSchemaObject) : null
