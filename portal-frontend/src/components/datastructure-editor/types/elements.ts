export type Visibility = 'public' | 'private' | 'protected' | 'package'

export type PrimitiveType = 'String' | 'Integer' | 'Boolean' | 'Number' | 'Date' | 'DateTime' | 'Uuid'

export type GeometryType =
  'Point' | 'LineString' | 'Polygon' | 'MultiPoint' | 'MultiLineString' | 'MultiPolygon' | 'GeometryCollection'

export interface TypeReference {
  id: string
  name: string
  isExternal?: boolean
  href?: string // For XMI external references
}

/** A type that an attribute with more than one type can allow: a primitive or a geometry type. */
export type ValueType = PrimitiveType | GeometryType

export type AttributeType = ValueType | TypeReference

export interface Parameter {
  id: string
  name: string
  type: AttributeType
  direction?: 'in' | 'out' | 'inout' | 'return'
  multiplicity?: string // e.g., "0..1", "1..*", "*"
}

/** JSON Schema keywords of a property that the editor does not edit, keyed by keyword. */
export type SchemaKeywords = Record<string, unknown>

export type AttributeMeta = {
  gisInfo?: {
    crs: string
  }
  /**
   * Keywords of the property that the editor does not edit (for example `x-core-ngsi-type` or
   * `description`). The import keeps them and the export writes them back unchanged.
   */
  schemaKeywords?: SchemaKeywords
  /** The same for the `items` schema of a many-valued property. */
  itemSchemaKeywords?: SchemaKeywords
}
export interface Attribute {
  id: string
  name: string
  type: AttributeType
  /**
   * More types a value may have besides `type` (JSON Schema `anyOf`): primitive and geometry
   * types. Only for such a `type`. The attribute holds one value of one of these types, not a list.
   */
  additionalTypes?: ValueType[]
  visibility?: Visibility
  isStatic?: boolean
  isId?: boolean
  isReadonly?: boolean
  multiplicity?: string
  defaultValue?: string
  /**
   * The JSON Schema `format` of a `String` value (of each item, when many-valued), e.g. `uri`. A
   * `ref…` attribute with format `uri` is an NGSI-LD Relationship.
   */
  format?: string
  meta?: AttributeMeta
}

export interface Operation {
  id: string
  name: string
  returnType?: AttributeType
  visibility?: Visibility
  isStatic?: boolean
  isAbstract?: boolean
  parameters: Parameter[]
}

export interface EnumLiteral {
  id: string
  name: string
  value?: string | number
}

export type ElementType = 'class' | 'interface' | 'abstractClass' | 'enumeration'

export interface BaseDatastructureElement {
  id: string
  name: string
  type: ElementType
  stereotype?: string
  documentation?: string
  package?: string
  /**
   * Marks this element as the designated document root of the diagram. At most one element may
   * carry the flag (the editor enforces radio semantics); when set it overrides the containment
   * derivation in `resolveRootElement`.
   */
  isRoot?: boolean
}

export interface ClassElement extends BaseDatastructureElement {
  type: 'class'
  attributes: Attribute[]
  operations: Operation[]
  isAbstract?: boolean
}

export interface InterfaceElement extends BaseDatastructureElement {
  type: 'interface'
  operations: Operation[]
}

export interface AbstractClassElement extends BaseDatastructureElement {
  type: 'abstractClass'
  attributes: Attribute[]
  operations: Operation[]
}

export interface EnumerationElement extends BaseDatastructureElement {
  type: 'enumeration'
  literals: EnumLiteral[]
}

export type DatastructureElement = ClassElement | InterfaceElement | AbstractClassElement | EnumerationElement

// Relationship types. The full historical vocabulary; the supported subset a user may actually draw
// or pick is defined once as RELATIONSHIP_TYPES in constants/relationshipTypes.ts. Out-of-scope
// types are not rejected — legacy models keep them — but carry no semantics and are ignored on export.
export type RelationshipType =
  'association' | 'aggregation' | 'composition' | 'inheritance' | 'realization' | 'dependency'

export interface Relationship {
  id: string
  type: RelationshipType
  source: string // DatastructureElement id
  target: string // DatastructureElement id
  sourceMultiplicity?: string
  targetMultiplicity?: string
  sourceRole?: string
  targetRole?: string
  name?: string
  isNavigable?: boolean
  isBidirectional?: boolean
}

export const hasAttributes = (element: DatastructureElement): element is ClassElement | AbstractClassElement => {
  return element.type === 'class' || element.type === 'abstractClass'
}
