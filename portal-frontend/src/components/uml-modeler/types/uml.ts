export type Visibility = 'public' | 'private' | 'protected' | 'package'

export type UMLPrimitiveType = 'String' | 'Integer' | 'Boolean' | 'Number' | 'Date' | 'DateTime' | 'Uuid'

export type UMLGeometryType =
  'Point' | 'LineString' | 'Polygon' | 'MultiPoint' | 'MultiLineString' | 'MultiPolygon' | 'GeometryCollection'

export interface UMLTypeReference {
  id: string
  name: string
  isExternal?: boolean
  href?: string // For XMI external references
}

export type UMLType = UMLPrimitiveType | UMLGeometryType | UMLTypeReference

export interface UMLParameter {
  id: string
  name: string
  type: UMLType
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
export interface UMLAttribute {
  id: string
  name: string
  type: UMLType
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

export interface UMLOperation {
  id: string
  name: string
  returnType?: UMLType
  visibility?: Visibility
  isStatic?: boolean
  isAbstract?: boolean
  parameters: UMLParameter[]
}

export interface UMLEnumLiteral {
  id: string
  name: string
  value?: string | number
}

export type UMLElementType = 'class' | 'interface' | 'abstractClass' | 'enumeration'

export interface BaseUMLElement {
  id: string
  name: string
  type: UMLElementType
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

export interface UMLClass extends BaseUMLElement {
  type: 'class'
  attributes: UMLAttribute[]
  operations: UMLOperation[]
  isAbstract?: boolean
}

export interface UMLInterface extends BaseUMLElement {
  type: 'interface'
  operations: UMLOperation[]
}

export interface UMLAbstractClass extends BaseUMLElement {
  type: 'abstractClass'
  attributes: UMLAttribute[]
  operations: UMLOperation[]
}

export interface UMLEnumeration extends BaseUMLElement {
  type: 'enumeration'
  literals: UMLEnumLiteral[]
}

export type UMLElement = UMLClass | UMLInterface | UMLAbstractClass | UMLEnumeration

// Relationship types. The full historical vocabulary; the supported subset a user may actually draw
// or pick is defined once as RELATIONSHIP_PALETTE_ITEMS in constants/paletteItems.ts. Out-of-scope
// types are not rejected — legacy models keep them — but carry no semantics and are ignored on export.
export type UMLRelationshipType =
  'association' | 'aggregation' | 'composition' | 'inheritance' | 'realization' | 'dependency'

export interface UMLRelationship {
  id: string
  type: UMLRelationshipType
  source: string // UMLElement id
  target: string // UMLElement id
  sourceMultiplicity?: string
  targetMultiplicity?: string
  sourceRole?: string
  targetRole?: string
  name?: string
  isNavigable?: boolean
  isBidirectional?: boolean
}

// Helper functions
export const isClassifierElement = (element: UMLElement): element is UMLClass | UMLInterface | UMLAbstractClass => {
  return ['class', 'interface', 'abstractClass'].includes(element.type)
}

export const hasAttributes = (element: UMLElement): element is UMLClass | UMLAbstractClass => {
  return element.type === 'class' || element.type === 'abstractClass'
}

export const hasOperations = (element: UMLElement): element is UMLClass | UMLInterface | UMLAbstractClass => {
  return ['class', 'interface', 'abstractClass'].includes(element.type)
}

export const isAbstractElement = (element: UMLElement): boolean => {
  return (
    element.type === 'abstractClass' ||
    element.type === 'interface' ||
    (element.type === 'class' && (element as UMLClass).isAbstract === true)
  )
}
