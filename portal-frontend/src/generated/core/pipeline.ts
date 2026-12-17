// Generated from https://civitasconnect.digital/core/pipeline/v1 — do not edit. Run `npm run generate:core-types` to regenerate.
import { z } from 'zod'

// ── $defs ──────────────────────────────────────────────────────────────────

/** Visual position in the pipeline canvas (x/y coordinates in pixels). */
export const PositionSchema = z.object({
  x: z.number().optional(),
  y: z.number().optional(),
})

/** Common fields shared by all pipeline nodes. */
const PipelineNodeBaseSchema = z.object({
  id: z.string(),
  kind: z.string(),
  label: z.string().optional(),
  description: z.string().optional(),
  'x-ui-position': PositionSchema.optional(),
})

/** Entry point of the pipeline. Exactly one per pipeline. */
export const StartNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('start'),
})

/** Exit point of the pipeline. Exactly one per pipeline. */
export const EndNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('end'),
})

/** Scheduled trigger — fires the pipeline's source on a cron schedule (e.g. a polling SQL source). */
export const CronNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('cron'),
  /** Quartz/NiFi cron expression, e.g. '0 0/5 * * * ?'. */
  cronExpression: z.string().optional(),
  /** Human-readable schedule preview (editor hint). */
  cronPreview: z.string().optional(),
})

/** Reads structured data from a DataSource (e.g. MQTT broker). */
export const SourceNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('source'),
  /**
   * CORE URN of the referenced DataSource.
   * @coreRef { type: "urn:core:type:DataSource" }
   */
  sourceRef: z.string().optional(),
  /** Identifier of the API call that the node reads, for an HTTP/REST Data source. Absent for other connector types. */
  apiCallId: z
    .string()
    .regex(
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
      'Must match ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
    )
    .optional(),
})

/** Filters events with a boolean expression. */
export const FilterNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('filter'),
  expression: z.string(),
})

/** Enriches events through a lookup source. */
export const EnrichNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('enrich'),
  /**
   * CORE URN of the DataSource used for enrichment lookups.
   * @coreRef { type: "urn:core:type:DataSource" }
   */
  lookupSourceRef: z.string(),
  lookupKey: z.string(),
})

/** Applies a declarative field mapping to transform the data stream. */
export const MappingNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('mapping'),
  /**
   * CORE URN of the referenced Mapping.
   * @coreRef { type: "urn:core:type:Mapping" }
   */
  mappingRef: z.string().optional(),
})

/** Writes transformed data into a Data storage of the Dataset. The node refers to the storage by its ':latest' URN and selects what it writes into. */
export const SinkNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('sink'),
  /**
   * CORE URN of the Data storage (DataSink) the node writes into, in its ':latest' form.
   * @coreRef { type: "urn:core:type:DataSink" }
   */
  sinkRef: z.string().optional(),
  /** PostGIS storage: identifier of the table of the storage the node writes into. The node writes with the Data structure version of that table. */
  tableId: z
    .string()
    .regex(
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
      'Must match ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
    )
    .optional(),
  /** FROST storage: the write logic of the node: the data model it expects, the write operation it applies and the references it resolves. There is no default; the Dataset cannot be released while a node has no port. */
  port: z.enum(['Things', 'Observations', 'Datastream', 'ThingTree']).optional(),
  /**
   * FROST storage: versioned CORE URN of the Thing-shaped target structure (optional).
   * @coreRef { type: "urn:core:type:DataStructure" }
   */
  element: z
    .string()
    .regex(
      /^urn:core:[^:]+:[^:]+:(datastructure|element):[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
      'Must be a versioned CORE DataStructure URN',
    )
    .optional(),
  /** NGSI-LD storage: identifier of the entity type of the storage the node writes. The node writes with the Data structure version of that entity type. */
  entityTypeId: z
    .string()
    .regex(
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
      'Must match ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
    )
    .optional(),
})

/** Splits one incoming flow record into multiple outgoing records. */
export const SplitNodeSchema = PipelineNodeBaseSchema.extend({
  kind: z.literal('split'),
})

/** Discriminated union of all pipeline node types. The 'kind' property selects the concrete type. */
export const PipelineNodeSchema = z.discriminatedUnion('kind', [
  StartNodeSchema,
  EndNodeSchema,
  CronNodeSchema,
  SourceNodeSchema,
  FilterNodeSchema,
  EnrichNodeSchema,
  MappingNodeSchema,
  SinkNodeSchema,
  SplitNodeSchema,
])

/** A directed connection between two pipeline nodes. */
export const PipelineEdgeSchema = z.object({
  id: z.string(),
  /** ID of the source node. */
  source: z.string(),
  /** ID of the target node. */
  target: z.string(),
  label: z.string().optional(),
  /** 'data' edges carry the transformed payload; 'control' edges signal completion. */
  kind: z.enum(['data', 'control']).optional(),
})

// ── Root schema ────────────────────────────────────────────────────────────

/** A CORE integration pipeline — a directed acyclic graph (DAG) connecting data sources, mapping transformations, and data sinks. Each exported Pipeline document carries '$schema': 'https://civitasconnect.digital/core/pipeline/v1'. */
export const PipelineSchema = z.object({
  $schema: z.enum([
    'https://civitasconnect.digital/core/pipeline/v1',
    'https://civitasconnect.digital/core-dataset/v1#/$defs/Pipeline',
  ]),
  /** Versioned CORE URN of this Pipeline. */
  id: z
    .string()
    .regex(
      /^urn:core:[^:]+:[^:]+:pipeline:[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
      'Must be a versioned CORE Pipeline URN',
    ),
  /** Human-readable display name. */
  title: z.string().optional(),
  description: z.string().optional(),
  /** When true, MiNiFi emits additional debug log events. */
  debug: z.boolean().optional(),
  /** Ordered list of pipeline nodes. */
  nodes: z.array(PipelineNodeSchema),
  /** Connections between nodes. */
  edges: z.array(PipelineEdgeSchema),
})

// ── Inferred TypeScript types ──────────────────────────────────────────────

export type Position = z.infer<typeof PositionSchema>
export type StartNode = z.infer<typeof StartNodeSchema>
export type EndNode = z.infer<typeof EndNodeSchema>
export type CronNode = z.infer<typeof CronNodeSchema>
export type SourceNode = z.infer<typeof SourceNodeSchema>
export type FilterNode = z.infer<typeof FilterNodeSchema>
export type EnrichNode = z.infer<typeof EnrichNodeSchema>
export type MappingNode = z.infer<typeof MappingNodeSchema>
export type SinkNode = z.infer<typeof SinkNodeSchema>
export type SplitNode = z.infer<typeof SplitNodeSchema>
export type PipelineNode = z.infer<typeof PipelineNodeSchema>
export type PipelineEdge = z.infer<typeof PipelineEdgeSchema>
export type Pipeline = z.infer<typeof PipelineSchema>
