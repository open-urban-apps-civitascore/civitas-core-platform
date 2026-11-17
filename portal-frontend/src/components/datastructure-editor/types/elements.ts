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

export type AttributeType = PrimitiveType | GeometryType | TypeReference

export interface Parameter {
  id: string
  name: string
  type: AttributeType
  direction?: 'in' | 'out' | 'inout' | 'return'
  multiplicity?: string // e.g., "0..1", "1..*", "*"
}

export type AttributeMeta = {
  gisInfo?: {
    crs: string
  }
}
export interface Attribute {
  id: string
  name: string
  type: AttributeType
  visibility?: Visibility
  isStatic?: boolean
  isId?: boolean
  isReadonly?: boolean
  multiplicity?: string
  defaultValue?: string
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
// or pick is defined once as RELATIONSHIP_PALETTE_ITEMS in constants/paletteItems.ts. Out-of-scope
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

// Helper functions
export const isClassifierElement = (
  element: DatastructureElement,
): element is ClassElement | InterfaceElement | AbstractClassElement => {
  return ['class', 'interface', 'abstractClass'].includes(element.type)
}

export const hasAttributes = (element: DatastructureElement): element is ClassElement | AbstractClassElement => {
  return element.type === 'class' || element.type === 'abstractClass'
}

export const hasOperations = (
  element: DatastructureElement,
): element is ClassElement | InterfaceElement | AbstractClassElement => {
  return ['class', 'interface', 'abstractClass'].includes(element.type)
}

export const isAbstractElement = (element: DatastructureElement): boolean => {
  return (
    element.type === 'abstractClass' ||
    element.type === 'interface' ||
    (element.type === 'class' && (element as ClassElement).isAbstract === true)
  )
}
