import type { LucideIcon } from 'lucide-react'
import { Binary, Calendar, CalendarClock, Clock, Combine, Fingerprint, Hash, MapPin, Type } from 'lucide-react'

import { ATTRIBUTE_TYPE_GROUPED_OPTIONS } from '@/components/datastructure-editor/constants/attributeTypes'
import { readStoredType } from '@/components/datastructure-editor/services/legacyTypes'
import type { ConfigField, PortDef, TransformDef } from '@/components/node-editor/types'
import { buildRegistry } from '@/components/node-editor/types'

import { PRIMITIVE } from '../../../_constants/fieldTypes'
import type { ConversionOp, OpNode, TransformOp, ValueNode } from '../_types'
import { GEOMETRY, NUMERIC_SUBTYPES } from '../_types'

/** A registry entry: the single source of truth for a node's ports, config and compiled op. */
export interface MappingTransformDef extends TransformDef {
  type: TransformOp
  op: TransformOp
  toValueNode: (inputs: ValueNode[], config: Record<string, unknown>) => ValueNode
  opInputs: (op: OpNode) => ValueNode[]
  opConfig: (op: OpNode) => Record<string, unknown>
  /** Per-field config errors as i18n keys, relative to `pipelineEditor.mappingEditor`. */
  validate?: (config: Record<string, unknown>) => Record<string, string> | undefined
  /** Per-field placeholder overrides driven by the current config, e.g. a format hint that
   *  depends on another field's value (the Literal node's value hint depends on its type). */
  placeholders?: (config: Record<string, unknown>) => Record<string, string> | undefined
  visibleFields?: (config: Record<string, unknown>) => readonly string[]
}

const scalar = (id: string, label: string, dataType?: string): PortDef => ({ id, label, type: 'scalar', dataType })
const geometry = (id: string, label: string, dataType?: string): PortDef => ({ id, label, type: 'geometry', dataType })

/** Port label for a conversion input, derived from what the port actually accepts. */
const inputLabel = (inSubtype?: string, accepts?: readonly string[]): string =>
  accepts?.join(' / ') ?? inSubtype ?? 'any scalar'

/** stringConcat is variadic; ports are grown on demand and persisted on the node. */
export const concatInputPorts = (count: number): PortDef[] =>
  Array.from({ length: Math.max(2, count) }, (_, i) => scalar(`in${i}`, `value ${i + 1}`))

const patternField: ConfigField = {
  key: 'pattern',
  label: 'transforms.toDate.fields.pattern.label',
  control: 'text',
  default: 'yyyy-MM-dd',
}

export const toDateTimeInputPorts = (inputType: unknown): PortDef[] => {
  // A PostgreSQL timestamp can be declared DateTime but arrive from NiFi as epoch text.
  const accepts = inputType === 'epoch' ? ['str', 'int', 'number', 'datetime'] : ['str', 'datetime']
  return [{ ...scalar('in', inputLabel(undefined, accepts)), accepts }]
}

/**
 * Build a conversion node definition.
 * @param inSubtype  The actual primitive subtype for type-matching (undefined = accepts any scalar)
 * @param outSubtype The actual primitive subtype produced
 * @param label  Display label for the node; defaults to the op name. Decoupled from `op` so the
 *   UI can show a different name (e.g. "toNumber") while the wire op stays the backend contract token.
 * @param accepts  When set, the input port accepts exactly these source subtypes (membership test)
 *   instead of the exact-match on `inSubtype` — e.g. numeric conversions accept str/int/number only.
 */
const conversion = (
  type: ConversionOp,
  inSubtype: string | undefined,
  outSubtype: string,
  icon: LucideIcon,
  config: ConfigField[] = [],
  label: string = type,
  accepts?: readonly string[],
): MappingTransformDef => ({
  type,
  category: 'categories.conversionFunctions',
  label,
  description: `transforms.${type}.description`,
  icon,
  inputs: [{ ...scalar('in', inputLabel(inSubtype, accepts), inSubtype), ...(accepts ? { accepts } : {}) }],
  outputs: [scalar('out', outSubtype, outSubtype)],
  config,
  op: type,
  toValueNode: (inputs, cfg) => {
    const node = { op: type, input: inputs[0] ?? '' } as Extract<OpNode, { op: ConversionOp }>
    if (cfg.pattern) node.pattern = String(cfg.pattern)
    return node
  },
  opInputs: op => ('input' in op ? [op.input] : []),
  opConfig: op => ('pattern' in op && op.pattern != null ? { pattern: op.pattern } : {}),
})

/** Default attribute type name for a freshly-dropped Literal node. */
export const LITERAL_DEFAULT_TYPE = 'String'

/**
 * The attribute type of a saved Literal node. A mapping saved before a type was retired still names it,
 * and the node reads it as the type that replaced it, as the structure editor does.
 */
export const literalTypeOf = (valueType?: string): string => readStoredType(valueType ?? LITERAL_DEFAULT_TYPE)

/**
 * Given an attribute type name, returns the output PortDef for a literal node.
 * Reuses adapter.ts's GEOMETRY set and PRIMITIVE map — single source of truth.
 * Geometries are first-class typed ports: their `dataType` is the concrete
 * geometry name (e.g. 'Point') so Point vs Polygon is matched by exact type;
 * other primitives → scalar port with the matching subtype.
 * The port label shows the configured value; while the value is empty it falls back to
 * the subtype, matching the conversion nodes.
 */
export const literalOutputPort = (typeName: string, value?: unknown): PortDef => {
  const isGeom = (GEOMETRY as Set<string>).has(typeName)
  const dataType = isGeom ? typeName : (PRIMITIVE[typeName] ?? 'str')
  const label = value == null || value === '' ? dataType : String(value)
  return { id: 'out', label, type: isGeom ? 'geometry' : 'scalar', dataType }
}

/**
 * Example WKT value shown as the Literal node's value field placeholder for each geometry type.
 * Coordinates are `lon lat`, like geoPoint.
 */
const LITERAL_GEOMETRY_EXAMPLES: Partial<Record<string, string>> = {
  Point: 'POINT(7.641 51.952)',
  LineString: 'LINESTRING(7.646 51.951, 7.64 51.952)',
  Polygon: 'POLYGON((7.641 51.952, 7.646 51.952, 7.646 51.951, 7.641 51.951, 7.641 51.952))',
  MultiPoint: 'MULTIPOINT((7.641 51.952), (7.646 51.951))',
  MultiLineString: 'MULTILINESTRING((7.646 51.951, 7.64 51.952))',
  MultiPolygon: 'MULTIPOLYGON(((7.641 51.952, 7.646 51.952, 7.646 51.951, 7.641 51.951, 7.641 51.952)))',
  GeometryCollection: 'GEOMETRYCOLLECTION(POINT(7.641 51.952))',
}

/**
 * Example value shown as the Literal node's value field placeholder
 */
const LITERAL_VALUE_HINTS: Partial<Record<string, string>> = {
  String: 'Münster',
  Integer: '42',
  Number: '3.14',
  Boolean: 'true',
  Date: '2024-01-31',
  DateTime: '2024-01-31T14:30:00+01:00',
  Uuid: '3fa85f64-5717-4562-b3fc-2c963f66afa6',
  ...LITERAL_GEOMETRY_EXAMPLES,
}

const literal: MappingTransformDef = {
  type: 'const',
  category: 'categories.literal',

  label: 'Literal',
  description: 'transforms.literal.description',
  icon: Hash,
  inputs: [],
  // Default output port is String (scalar/str); updated dynamically when type is changed.
  outputs: [literalOutputPort(LITERAL_DEFAULT_TYPE)],
  config: [
    {
      key: 'type',
      label: 'transforms.literal.fields.type.label',
      control: 'select',
      default: LITERAL_DEFAULT_TYPE,
      placeholder: 'transforms.literal.fields.type.placeholder',
      groupedOptions: ATTRIBUTE_TYPE_GROUPED_OPTIONS,
    },
    { key: 'value', label: 'transforms.literal.fields.value.label', control: 'text', default: '' },
  ],
  op: 'const',
  toValueNode: (_inputs, cfg) => ({
    op: 'const',
    value: cfg.value ?? '',
    ...(cfg.type ? { valueType: String(cfg.type) } : {}),
  }),
  opInputs: () => [],
  opConfig: op => (op.op === 'const' ? { value: op.value, type: literalTypeOf(op.valueType) } : {}),
  validate: cfg =>
    String(cfg.value ?? '').trim() === '' ? { value: 'transforms.literal.fields.value.required' } : undefined,
  placeholders: cfg => {
    const hint = LITERAL_VALUE_HINTS[String(cfg.type ?? LITERAL_DEFAULT_TYPE)]
    return hint ? { value: hint } : undefined
  },
}

const concat: MappingTransformDef = {
  type: 'concat',
  category: 'categories.recordPathFunctions',
  label: 'stringConcat',
  description: 'transforms.concat.description',
  icon: Combine,
  inputs: concatInputPorts(2),
  outputs: [scalar('out', 'str', 'str')],
  config: [
    {
      key: 'separator',
      label: 'transforms.concat.fields.separator.label',
      control: 'text',
      default: '',
    },
  ],
  op: 'concat',
  toValueNode: (inputs, cfg) => ({
    op: 'concat',
    ...(cfg.separator ? { separator: String(cfg.separator) } : {}),
    // concat is variadic: an unconnected port is simply absent, so drop empty slots.
    inputs: inputs.filter(v => v !== ''),
  }),
  opInputs: op => (op.op === 'concat' ? op.inputs : []),
  opConfig: op => (op.op === 'concat' ? { separator: op.separator ?? '' } : {}),
}

const geoPoint: MappingTransformDef = {
  type: 'geoPoint',
  category: 'categories.conversionFunctions',
  label: 'geoPoint',
  description: 'transforms.geoPoint.description',
  icon: MapPin,
  inputs: [scalar('lon', 'longitude', 'number'), scalar('lat', 'latitude', 'number')],
  outputs: [geometry('out', 'Point', 'Point')],
  config: [],
  op: 'geoPoint',
  toValueNode: inputs => ({
    op: 'geoPoint' as const,
    lon: inputs[0] ?? '',
    lat: inputs[1] ?? '',
  }),
  opInputs: op => (op.op === 'geoPoint' ? [op.lon, op.lat] : []),
  opConfig: () => ({}),
}

/**
 * Conversion nodes
 */
const conversions: MappingTransformDef[] = [
  conversion('toString', undefined, 'str', Type),
  conversion('toInt', undefined, 'int', Binary, [], 'toInt', NUMERIC_SUBTYPES),
  // Wire op stays 'toFloat' (backend contract); only the display label is 'toNumber'.
  conversion('toFloat', undefined, 'number', Binary, [], 'toNumber', NUMERIC_SUBTYPES),
  // No RecordPath function backs toUuid — the value is passed through and the sink parses it.
  // A uuid source needs no transform; it matches a uuid target directly.
  conversion('toUuid', 'str', 'uuid', Fingerprint),
  conversion('toDate', undefined, 'date', Calendar, [patternField], 'toDate', ['str', 'date']),
  {
    ...conversion('toDateTime', undefined, 'datetime', Clock, [], 'toDateTime', ['str', 'datetime']),
    config: [
      {
        key: 'inputType',
        label: 'transforms.toDateTime.fields.inputType.label',
        control: 'select',
        default: 'string',
        options: [
          { value: 'string', label: 'transforms.toDateTime.fields.inputType.string' },
          { value: 'epoch', label: 'transforms.toDateTime.fields.inputType.epoch' },
        ],
      },
      { ...patternField, label: 'transforms.toDateTime.fields.pattern.label', default: "yyyy-MM-dd'T'HH:mm:ssXXX" },
      {
        key: 'unit',
        label: 'transforms.toDateTime.fields.unit.label',
        control: 'select',
        default: 'milliseconds',
        options: [
          { value: 'seconds', label: 'transforms.toDateTime.fields.unit.seconds' },
          { value: 'milliseconds', label: 'transforms.toDateTime.fields.unit.milliseconds' },
        ],
      },
    ],
    inputs: toDateTimeInputPorts('string'),
    visibleFields: cfg => (cfg.inputType === 'epoch' ? ['inputType', 'unit'] : ['inputType', 'pattern']),
    toValueNode: (inputs, cfg) =>
      cfg.inputType === 'epoch'
        ? {
            op: 'toDateTime',
            input: inputs[0] ?? '',
            inputType: 'epoch',
            unit: cfg.unit === 'seconds' ? 'seconds' : 'milliseconds',
          }
        : { op: 'toDateTime', input: inputs[0] ?? '', pattern: String(cfg.pattern ?? "yyyy-MM-dd'T'HH:mm:ssXXX") },
    opConfig: op =>
      op.op === 'toDateTime'
        ? {
            inputType: op.inputType ?? 'string',
            pattern: op.pattern ?? "yyyy-MM-dd'T'HH:mm:ssXXX",
            unit: op.unit ?? 'milliseconds',
          }
        : {},
    validate: (cfg): Record<string, string> | undefined => {
      if (cfg.inputType === 'epoch') {
        return cfg.unit === 'seconds' || cfg.unit === 'milliseconds'
          ? undefined
          : { unit: 'transforms.toDateTime.fields.unit.required' }
      }
      return String(cfg.pattern ?? '').trim() ? undefined : { pattern: 'transforms.toDateTime.fields.pattern.required' }
    },
  },
  conversion(
    'format',
    undefined,
    'str',
    CalendarClock,
    [
      {
        ...patternField,
        label: 'transforms.format.fields.pattern.label',
      },
    ],
    'format',
    ['date', 'datetime'],
  ),
]

export const mappingRegistry = buildRegistry<MappingTransformDef>([literal, concat, geoPoint, ...conversions])

export const transformDef = (op: TransformOp) => mappingRegistry.byType[op]
