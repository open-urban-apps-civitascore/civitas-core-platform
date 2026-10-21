// Generated from https://civitasconnect.digital/core/datasink/v1 — do not edit. Run `npm run generate:core-types` to regenerate.
import { z } from 'zod'

// ── $defs ──────────────────────────────────────────────────────────────────

/** Writes to an OGC SensorThings API / FROST-Server. The port declares what the sink writes; the element references the mapping’s target structure by URN. */
export const FrostDataSinkSchema = z
  .object({
    $schema: z.enum([
      'https://civitasconnect.digital/core/datasink/v1',
      'https://civitasconnect.digital/core-dataset/v1#/$defs/DataSink',
    ]),
    /** Versioned CORE URN of this DataSink. */
    id: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:datasink:[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataSink URN',
      ),
    /** Human-readable display name. */
    title: z.string().optional(),
    description: z.string().optional(),
    /** OGC SensorThings / FROST-Server target. */
    connectionType: z.literal('frost'),
    /** The write logic of the sink: the data model it expects, the write operation it applies and the references it resolves. There is no default — a sink without a port is not configured, and the Dataset does not publish. */
    port: z.enum(['Things', 'Observations', 'Datastream', 'ThingTree']).optional(),
    /**
     * Versioned CORE URN of the DataStructure describing the Thing-shaped target structure.
     * @coreRef { type: "urn:core:type:DataStructure" }
     */
    element: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:(datastructure|element):[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataStructure URN',
      )
      .optional(),
  })
  .strict()

/** Writes rows into a PostGIS table. */
export const PostgisDataSinkSchema = z
  .object({
    $schema: z.enum([
      'https://civitasconnect.digital/core/datasink/v1',
      'https://civitasconnect.digital/core-dataset/v1#/$defs/DataSink',
    ]),
    /** Versioned CORE URN of this DataSink. */
    id: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:datasink:[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataSink URN',
      ),
    /** Human-readable display name. */
    title: z.string().optional(),
    description: z.string().optional(),
    /** PostGIS table target. */
    connectionType: z.literal('postgis'),
    /** Target PostGIS table name. */
    tableName: z.string(),
    /**
     * Versioned CORE URN of the DataStructure describing the row format written to the table.
     * @coreRef { type: "urn:core:type:DataStructure" }
     */
    element: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:(datastructure|element):[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataStructure URN',
      ),
  })
  .strict()

/** Writes the entities of one NGSI-LD entity type into the NGSI-LD context broker; the entity IDs carry the dataset ID. */
export const NgsiLdDataSinkSchema = z
  .object({
    $schema: z.enum([
      'https://civitasconnect.digital/core/datasink/v1',
      'https://civitasconnect.digital/core-dataset/v1#/$defs/DataSink',
    ]),
    /** Versioned CORE URN of this DataSink. */
    id: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:datasink:[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataSink URN',
      ),
    /** Human-readable display name. */
    title: z.string().optional(),
    description: z.string().optional(),
    /** NGSI-LD context broker target. */
    connectionType: z.literal('ngsi_ld'),
    /**
     * Versioned CORE URN of the DataStructure describing the NGSI-LD entities of this entity type.
     * @coreRef { type: "urn:core:type:DataStructure" }
     */
    element: z
      .string()
      .regex(
        /^urn:core:[^:]+:[^:]+:(datastructure|element):[^:]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[^:]+)?$/,
        'Must be a versioned CORE DataStructure URN',
      ),
    /** NGSI-LD entity type of the entities this sink writes. Unique among the NGSI-LD sinks of a dataset. */
    entityType: z.string().regex(/^[A-Za-z][A-Za-z0-9_]{0,62}$/, 'Must match ^[A-Za-z][A-Za-z0-9_]{0,62}$'),
    /** URL patterns that client subscriptions of the dataset's NGSI-LD API may notify. '*' is a whole host label and matches one or more labels, and the last two labels have no '*'; the scheme is https, or http when the pattern says so. Loopback, private and cluster-internal hosts are not allowed. */
    notificationAllowlist: z.array(z.string()).optional(),
  })
  .strict()

// ── Root schema ────────────────────────────────────────────────────────────

/** Configuration for a data sink that receives transformed data from a CORE pipeline. The target is chosen by 'connectionType' (frost | postgis | ngsi_ld); each variant declares exactly the fields the pipeline engine (config-adapter → NiFi) reads. 'element' references, by versioned CORE URN, the DataStructure describing the output row/entity format — Model Forge records it as a datasink-element dependency edge. */
export const DataSinkSchema = z.discriminatedUnion('connectionType', [
  FrostDataSinkSchema,
  PostgisDataSinkSchema,
  NgsiLdDataSinkSchema,
])

// ── Inferred TypeScript types ──────────────────────────────────────────────

export type FrostDataSink = z.infer<typeof FrostDataSinkSchema>
export type PostgisDataSink = z.infer<typeof PostgisDataSinkSchema>
export type NgsiLdDataSink = z.infer<typeof NgsiLdDataSinkSchema>
export type DataSink = z.infer<typeof DataSinkSchema>
