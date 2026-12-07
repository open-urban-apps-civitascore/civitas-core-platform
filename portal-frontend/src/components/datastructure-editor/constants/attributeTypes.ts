import type { GroupedOption } from '@/components/select/grouped-select/GroupedSelect'

import type { GeometryType, PrimitiveType } from '../types/elements'

// Selectable primitive and geometry types. The `PrimitiveType` /
// `GeometryType` unions are the source of truth; these lists drive the
// type dropdowns and are checked against those unions at compile time.
export const PRIMITIVE_TYPES: readonly PrimitiveType[] = [
  'String',
  'Integer',
  'Boolean',
  'Number',
  'Date',
  'DateTime',
  'Uuid',
]

export const GEOMETRY_TYPES: readonly GeometryType[] = [
  'Point',
  'LineString',
  'Polygon',
  'MultiPoint',
  'MultiLineString',
  'MultiPolygon',
  'GeometryCollection',
]

// Shared grouped options for any attribute type dropdown (attribute editor, literal node, ...),
// so every picker groups and orders types the same way.
export const ATTRIBUTE_TYPE_GROUPED_OPTIONS: GroupedOption[] = [
  { label: 'Primitive Types', options: PRIMITIVE_TYPES.map(type => ({ label: type, value: type })) },
  { label: 'Geometry Types', options: GEOMETRY_TYPES.map(type => ({ label: type, value: type })) },
]

// JSON Schema formats the attribute editor offers for a String value. Date, DateTime and Uuid are
// types of their own. A `ref…` attribute with format `uri` is an NGSI-LD Relationship.
export const STRING_FORMATS = ['uri', 'time'] as const

export type StringFormat = (typeof STRING_FORMATS)[number]

// Default multiplicity values
export const MULTIPLICITY_VALUES = [
  '', // No multiplicity
  '1', // Exactly one
  '0..1', // Zero or one
  '1..*', // One or more
  '0..*', // Zero or more
  '*', // Many (shorthand for 0..*)
]

// Cardinalities offered by the per-property dropdown (issue #1707). These drive
// the JSON Schema mapping: `..1` values stay scalar, `..*` values become arrays;
// a lower bound of 1 marks the property as `required`. Deliberately omits the
// `*` shorthand that MULTIPLICITY_VALUES carries for relationship edges, since
// it would be redundant with `0..*` here.
export const PROPERTY_CARDINALITY_VALUES = ['0..1', '1', '0..*', '1..*'] as const

export type PropertyCardinality = (typeof PROPERTY_CARDINALITY_VALUES)[number]

/**
 * Maps a stored `multiplicity` value to the cardinality the dropdown should
 * display. An unset multiplicity is treated as `1` (exactly one) everywhere
 * downstream (see {@link parseMultiplicity}), so it surfaces as `1`.
 */
export const cardinalityForDisplay = (multiplicity?: string): string => multiplicity || '1'

/**
 * Maps a dropdown selection back to the value to persist on the attribute.
 * Selecting `1` clears the field (writes `undefined`) because unset already
 * means exactly-one downstream; persisting a literal `"1"` would needlessly
 * mutate models that previously had no multiplicity set.
 */
export const cardinalityForStorage = (value: string): string | undefined => (value === '1' ? undefined : value)

// Stereotypes
export const STEREOTYPES = {
  class: ['<<entity>>', '<<boundary>>', '<<control>>', '<<utility>>', '<<service>>'],
  interface: ['<<interface>>', '<<service>>', '<<repository>>', '<<component>>'],
  abstractClass: ['<<abstract>>', '<<template>>', '<<mixin>>'],
  enumeration: ['<<enumeration>>', '<<codelist>>'],
}

// Default naming patterns
export const DEFAULT_NAMES = {
  class: 'NeueKlasse',
  interface: 'NeuesInterface',
  abstractClass: 'NeueAbstrakteKlasse',
  enumeration: 'NeueAufzaehlung',
  attribute: 'neuesAttribut',
  operation: 'neueOperation',
  parameter: 'parameter',
}

// Node dimensions and styling constants
export const NODE_DIMENSIONS = {
  minWidth: 150,
  minHeight: 80,
  headerHeight: 30,
  sectionPadding: 8,
  lineHeight: 20,
  separatorHeight: 1,
}

// Color scheme for elements
export const ELEMENT_COLORS = {
  class: {
    background: '#fff2cc',
    border: '#a88b3b',
    text: '#333333',
    // The kind in the node header, darker than the border so it stays readable.
    kind: '#7d6620',
  },
  interface: {
    background: '#e1d5e7',
    border: '#9673a6',
    text: '#333333',
    kind: '#9673a6',
  },
  abstractClass: {
    background: '#dae8fc',
    border: '#6c8ebf',
    text: '#333333',
    kind: '#6c8ebf',
  },
  enumeration: {
    background: '#efebfb',
    border: '#8c7bd1',
    text: '#333333',
    kind: '#8c7bd1',
  },
  // A node that cannot be edited keeps the border of its type.
  readOnly: {
    background: '#f4f4f5',
  },
  // A selected node gets a thicker border and a light halo around it.
  selected: {
    border: '#2d68a8',
    shadow: '0 0 0 5px rgba(45, 104, 168, 0.25)',
  },
  invalid: {
    border: 'var(--destructive)',
    selectedShadow: '0 0 0 5px rgba(45, 104, 168, 0.5)',
  },
}
