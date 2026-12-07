import { MISMATCH_COLOR } from '@/components/node-editor'
import type { PortType } from '@/components/node-editor/types'

/** Visual style applied to edges that carry array (one-to-many) values. */
export const ARRAY_EDGE_STYLE = { strokeWidth: 3, stroke: 'hsl(var(--primary))' }

/** Overlaid on edges whose endpoints no longer type-match; same red as a mismatched port. */
export const INVALID_EDGE_STYLE = { stroke: MISMATCH_COLOR }

// ---------------------------------------------------------------------------
// Field tree (produced by the schema adapter, consumed by the MegaNodes)
// ---------------------------------------------------------------------------

/**
 * Concrete geometry types are first-class field types, but they are separate from
 * scalar primitives so Point vs Polygon mismatches can be handled explicitly.
 */
export type GeometryType =
  'Point' | 'LineString' | 'Polygon' | 'MultiPoint' | 'MultiLineString' | 'MultiPolygon' | 'GeometryCollection'

export type FieldType =
  'str' | 'int' | 'number' | 'bool' | 'date' | 'datetime' | 'uuid' | GeometryType | 'array' | 'object'

export const GEOMETRY: ReadonlySet<GeometryType> = new Set<GeometryType>([
  'Point',
  'LineString',
  'Polygon',
  'MultiPoint',
  'MultiLineString',
  'MultiPolygon',
  'GeometryCollection',
])

export const PRIMITIVE: Record<string, FieldType> = {
  String: 'str',
  Uuid: 'uuid',
  Integer: 'int',
  Number: 'number',
  Boolean: 'bool',
  Date: 'date',
  DateTime: 'datetime',
}

/** Type guard: is the given type name one of the concrete geometry types? */
export const isGeometryType = (value: string): value is GeometryType => (GEOMETRY as ReadonlySet<string>).has(value)

export interface FieldNode {
  /** JSONPath, e.g. "$.klassen[].name" */
  path: string
  name: string
  type: FieldType
  portType: PortType
  /** Whether the field is required (UML {id} or multiplicity lower bound >= 1); absent = optional. */
  required?: boolean
  /** Whether the field carries the x-core-primaryKey marker (UML {id}); absent = no. */
  primaryKey?: boolean
  /**
   * The scalar types a value of the field can have, when the structure allows more than one (JSON
   * Schema `anyOf`). `type` is then the first of them. Absent = the value has only `type`.
   */
  anyOf?: readonly FieldType[]
  children?: FieldNode[]
}

/** The scalar types a value of the field can have: its `anyOf` types, else its own type. */
export const valueTypesOf = (field: FieldNode): readonly FieldType[] => field.anyOf ?? [field.type]

/** Whether every value the source field can carry is a value the target field allows. */
export const fieldTypesCompatible = (source: FieldNode, target: FieldNode): boolean => {
  const targetTypes = valueTypesOf(target)
  return valueTypesOf(source).every(type => targetTypes.includes(type))
}

/**
 * Source subtypes a numeric conversion input (toInt/toNumber) accepts. Everything else — uuid, bool,
 * date, datetime, geometry — has no meaningful numeric coercion and is rejected. Used as a port's
 * `accepts` set.
 */
export const NUMERIC_SUBTYPES: readonly FieldType[] = ['str', 'int', 'number']

/** The port category is a pure function of the field type. */
export const portTypeFor = (type: FieldType): PortType => {
  if (type === 'array') return 'array'
  if (type === 'object') return 'object'
  if (isGeometryType(type)) return 'geometry'
  return 'scalar'
}

/**
 * The single {@link FieldNode} factory for every tree producer: derives `portType` from `type` and
 * keeps `required`/`children` absent rather than false/empty, so all producers emit the same
 * canonical node shape.
 */
export const field = (
  path: string,
  name: string,
  type: FieldType,
  required: boolean,
  children?: FieldNode[],
): FieldNode => ({
  path,
  name,
  type,
  portType: portTypeFor(type),
  ...(required ? { required } : {}),
  ...(children && children.length > 0 ? { children } : {}),
})

/**
 * A field that allows more than one scalar type: `type` is the first of them. Fewer than two
 * distinct types give a plain field of that type.
 */
export const anyOfField = (path: string, name: string, types: readonly FieldType[], required: boolean): FieldNode => {
  const distinct = [...new Set(types)]
  const plain = field(path, name, distinct[0], required)
  return distinct.length > 1 ? { ...plain, anyOf: distinct } : plain
}

export interface SchemaTree {
  name: string
  /** data structure version, e.g. "4.0.0"; null for a draft. */
  version?: string | null
  fields: FieldNode[]
}

// ---------------------------------------------------------------------------
// Mapping config (spec §13) — the single saved artifact
// ---------------------------------------------------------------------------

/**
 * Conversion ops aligned with Apache NiFi RecordPath functions:
 *  toString  → NiFi toString(field, charset)   — any scalar → string
 *  toInt     → NiFi type coercion to INT        — str/number → int
 *  toFloat   → NiFi type coercion to FLOAT      — str/int → number
 *  toUuid    → no RecordPath call; the sink parses               — str → uuid
 *  toDate    → NiFi format(toDate(field, format), 'yyyy-MM-dd')  — str / date → date
 *  toDateTime→ NiFi toDate(field, format) or epoch formatting     — str / datetime / int / number → datetime
 *  format    → NiFi format(field, format)                        — date / datetime → str
 */
export type ConversionOp = 'toString' | 'toInt' | 'toFloat' | 'toUuid' | 'toDate' | 'toDateTime' | 'format'

export type OpNode =
  /** `valueType` is set only for a copy into a target with more than one type. */
  | { op: 'copy'; sourcePath: string; valueType?: CopyValueType }
  | { op: 'const'; value: unknown; valueType?: string }
  | { op: 'concat'; separator?: string; inputs: ValueNode[] }
  | {
      op: ConversionOp
      input: ValueNode
      pattern?: string
      inputType?: 'string' | 'epoch'
      unit?: 'seconds' | 'milliseconds'
    }
  | { op: 'geoPoint'; lon: ValueNode; lat: ValueNode }

/** A path string is shorthand for a copy. */
/**
 * The JSON type that a copy into a target with more than one type declares for its value, as the
 * mapping schema names it. `Any` is for a source with more than one type: the sink writes a number
 * or boolean literal as such and any other value as a string.
 */
export type CopyValueType = 'Integer' | 'Number' | 'Boolean' | 'Any'

export type ValueNode = string | OpNode

/** Ops with their own canvas node; 'copy' is the direct edge. */
export type TransformOp = Exclude<OpNode['op'], 'copy'>

export interface MappingConfig {
  /** JSON Schema URI — always "https://civitasconnect.digital/core/mapping/v1" */
  $schema?: string
  /** Versioned CORE URN of the source DataStructure, as the registry pinned the version. */
  source?: string
  /** Versioned CORE URN of the target DataStructure, as the registry pinned the version. */
  target?: string
  fields: Record<string, ValueNode>
  positions: Record<string, { x: number; y: number }>
}

export const emptyMappingConfig = (): MappingConfig => ({ fields: {}, positions: {} })

export const isOpNode = (v: ValueNode): v is OpNode => typeof v === 'object' && v !== null && 'op' in v
