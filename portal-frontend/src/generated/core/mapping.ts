// Generated from https://civitasconnect.digital/core/mapping/v1 — do not edit. Run `npm run generate:core-types` to regenerate.
import { z } from 'zod'

// ── $defs ──────────────────────────────────────────────────────────────────

/** Converts a formatted string or an epoch timestamp to a date-time value. */
export const ToDateTimeFieldOperationSchema: z.ZodType = z.lazy(() =>
  z.discriminatedUnion('inputType', [
    z
      .object({
        op: z.literal('toDateTime'),
        input: MappingFieldSchema,
        inputType: z.literal('string').optional(),
        /** Pattern used to parse the input string. */
        pattern: z.string().min(1),
      })
      .strict(),
    z
      .object({
        op: z.literal('toDateTime'),
        input: MappingFieldSchema,
        inputType: z.literal('epoch'),
        /** Unit of the epoch value. */
        unit: z.enum(['seconds', 'milliseconds']),
      })
      .strict(),
  ]),
)

/** A single field mapping rule. */
export const MappingOperationSchema: z.ZodType = z.lazy(() =>
  z.union([
    CopyFieldOperationSchema,
    ConcatFieldOperationSchema,
    ConstFieldOperationSchema,
    ToStringFieldOperationSchema,
    ToIntFieldOperationSchema,
    ToFloatFieldOperationSchema,
    ToUuidFieldOperationSchema,
    ToDateTimeFieldOperationSchema,
    ToDateFieldOperationSchema,
    FormatFieldOperationSchema,
    GeoPointFieldOperationSchema,
  ]),
)

/** A field mapping — either a shorthand input path string or a full operation object. */
export const MappingFieldSchema: z.ZodType = z.lazy(() => z.union([z.string(), MappingOperationSchema]))

/** Versioned CORE URN of a DataStructure that a Mapping binds, or the root Element URN of an imported model. */
export const StructureUrnSchema = z
  .string()
  .regex(
    /^urn:core:[^:]+:[^:]+:(datastructure|element):[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
    'Must be a versioned CORE DataStructure URN',
  )

/** Copies a value from an input field path. The path is given as 'sourcePath' (the mapping editor's field name) or 'input' (legacy alias); at least one must be present. */
export const CopyFieldOperationSchema = z
  .object({
    op: z.literal('copy'),
    /** JSONPath expression, e.g. '$.sensorId'. */
    input: z.string().optional(),
    /** JSONPath expression, e.g. '$.sensorId' (editor field name). */
    sourcePath: z.string().optional(),
    /** The JSON type of the copied value, for a target that allows more than one type (e.g. the FROST Observation result). The sink then writes the value as a JSON number or boolean, not as a string. 'Any' is for a source with more than one type: a number or boolean literal is written as such, any other value as a string. Absent = the sink treats the value as text. */
    valueType: z.enum(['Integer', 'Number', 'Boolean', 'Any']).optional(),
  })
  .strict()

/** Writes a constant literal value into the target field regardless of source data. */
export const ConstFieldOperationSchema = z
  .object({
    op: z.literal('const'),
    /** The constant value. Can be a string, number, or boolean. */
    value: z.unknown(),
    /** Optional editor hint for how to interpret 'value' (e.g. string/number/boolean). */
    valueType: z.string().optional(),
  })
  .strict()

/** Converts the input value to its string representation. */
export const ToStringFieldOperationSchema = z
  .object({
    op: z.literal('toString'),
    /** Value to convert — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
  })
  .strict()

/** Parses the input value as an integer. */
export const ToIntFieldOperationSchema = z
  .object({
    op: z.literal('toInt'),
    /** Value to convert — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
  })
  .strict()

/** Parses the input value as a floating-point number. */
export const ToFloatFieldOperationSchema = z
  .object({
    op: z.literal('toFloat'),
    /** Value to convert — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
  })
  .strict()

/** Converts the input string to a UUID. */
export const ToUuidFieldOperationSchema = z
  .object({
    op: z.literal('toUuid'),
    /** Value to convert — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
  })
  .strict()

/** Parses the input string into a date/time value using a date pattern. */
export const ToDateFieldOperationSchema = z
  .object({
    op: z.literal('toDate'),
    /** String value to parse — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
    /** Date pattern used to parse the input, e.g. 'yyyy-MM-dd'. */
    pattern: z.string(),
  })
  .strict()

/** Formats the input date/time value into a string using a date pattern. */
export const FormatFieldOperationSchema = z
  .object({
    op: z.literal('format'),
    /** Date/time value to format — a JSONPath string or a nested operation. */
    input: MappingFieldSchema,
    /** Date pattern used to format the output, e.g. 'yyyy-MM-dd'. */
    pattern: z.string(),
  })
  .strict()

/** Builds a GeoJSON-style point from a longitude and latitude input. */
export const GeoPointFieldOperationSchema = z
  .object({
    op: z.literal('geoPoint'),
    /** Longitude — a JSONPath string or a nested operation. */
    lon: MappingFieldSchema,
    /** Latitude — a JSONPath string or a nested operation. */
    lat: MappingFieldSchema,
  })
  .strict()

/** Concatenates multiple input field values with an optional separator. */
export const ConcatFieldOperationSchema = z
  .object({
    op: z.literal('concat'),
    /** Inputs concatenated in order — each a JSONPath string or a nested operation. */
    inputs: z.array(MappingFieldSchema).min(1),
    separator: z.string().optional(),
  })
  .strict()

// ── Root schema ────────────────────────────────────────────────────────────

/** A declarative field-to-field mapping between two CORE DataStructures. Each exported Mapping document carries '$schema': 'https://civitasconnect.digital/core/mapping/v1' so it is self-describing. */
export const MappingSchema = z.object({
  $schema: z.enum([
    'https://civitasconnect.digital/core/mapping/v1',
    'https://civitasconnect.digital/core-dataset/v1#/$defs/Mapping',
  ]),
  /** Versioned CORE URN of this Mapping. */
  id: z
    .string()
    .regex(
      /^urn:core:[^:]+:[^:]+:mapping:[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
      'Must be a versioned CORE Mapping URN',
    ),
  /** Human-readable display name. */
  title: z.string().optional(),
  description: z.string().optional(),
  /**
   * Versioned CORE URN of the source DataStructure (the structure being read from).
   * @coreRef { type: "urn:core:type:DataStructure" }
   */
  source: StructureUrnSchema.optional(),
  /**
   * Versioned CORE URN of the target DataStructure (the structure being written to).
   * @coreRef { type: "urn:core:type:DataStructure" }
   */
  target: StructureUrnSchema.optional(),
  /** Map of target field paths to their field operations. */
  fields: z.record(z.string(), MappingFieldSchema),
})

// ── Inferred TypeScript types ──────────────────────────────────────────────

export type ToDateTimeFieldOperation = z.infer<typeof ToDateTimeFieldOperationSchema>
export type MappingOperation = z.infer<typeof MappingOperationSchema>
export type MappingField = z.infer<typeof MappingFieldSchema>
export type StructureUrn = z.infer<typeof StructureUrnSchema>
export type CopyFieldOperation = z.infer<typeof CopyFieldOperationSchema>
export type ConstFieldOperation = z.infer<typeof ConstFieldOperationSchema>
export type ToStringFieldOperation = z.infer<typeof ToStringFieldOperationSchema>
export type ToIntFieldOperation = z.infer<typeof ToIntFieldOperationSchema>
export type ToFloatFieldOperation = z.infer<typeof ToFloatFieldOperationSchema>
export type ToUuidFieldOperation = z.infer<typeof ToUuidFieldOperationSchema>
export type ToDateFieldOperation = z.infer<typeof ToDateFieldOperationSchema>
export type FormatFieldOperation = z.infer<typeof FormatFieldOperationSchema>
export type GeoPointFieldOperation = z.infer<typeof GeoPointFieldOperationSchema>
export type ConcatFieldOperation = z.infer<typeof ConcatFieldOperationSchema>
export type Mapping = z.infer<typeof MappingSchema>
