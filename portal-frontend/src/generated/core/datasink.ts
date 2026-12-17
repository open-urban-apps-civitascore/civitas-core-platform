// Generated from https://civitasconnect.digital/core/datasink/v1 — do not edit. Run `npm run generate:core-types` to regenerate.
import { z } from 'zod'

// ── $defs ──────────────────────────────────────────────────────────────────

/** Writes to the OGC SensorThings API / FROST-Server project of the Dataset. The sink node selects the port and the target structure. */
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
  })
  .strict()

export const PostgisTableSchema = z
  .object({
    /** Identifier of the table, unique within the storage and kept across renames. Model Forge assigns it to a table that has none. */
    id: z
      .string()
      .regex(
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
        'Must match ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
      )
      .optional(),
    /** Name of the PostGIS table. It cannot change after the table is provisioned. */
    name: z.string().regex(/^[A-Za-z_][A-Za-z0-9_]{0,62}$/, 'Must match ^[A-Za-z_][A-Za-z0-9_]{0,62}$'),
    /**
     * Versioned CORE URN of the DataStructure describing the rows of the table. It cannot change after the table is provisioned.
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

/** Writes rows into tables of the PostGIS schema of the Dataset. The sink node selects one table. */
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
    /** The tables of the storage. Table names are unique in the Dataset, ignoring case. */
    tables: z.array(PostgisTableSchema).optional(),
  })
  .strict()

export const NgsiLdEntityTypeSchema = z
  .object({
    /** Identifier of the entity type, unique within the storage. Model Forge assigns it to an entity type that has none. */
    id: z
      .string()
      .regex(
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
        'Must match ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$',
      )
      .optional(),
    /** NGSI-LD entity type of the entities. */
    entityType: z.string().regex(/^[A-Za-z][A-Za-z0-9_]{0,62}$/, 'Must match ^[A-Za-z][A-Za-z0-9_]{0,62}$'),
    /**
     * Versioned CORE URN of the DataStructure of the entities of this type. It is fixed when the entity type is created.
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

/** Writes NGSI-LD entities into the context broker tenant of the Dataset. The storage lists its entity types; a sink node selects one. */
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
    /** The entity types of the storage, each with one Data structure version. */
    entityTypes: z.array(NgsiLdEntityTypeSchema).optional(),
  })
  .strict()

// ── Root schema ────────────────────────────────────────────────────────────

/** Definition of a Data storage of a Dataset. A Dataset has at most one Data storage per 'connectionType' (frost | postgis | ngsi_ld). A sink node of a Pipeline refers to the storage by its ':latest' URN and selects what it writes into: a table (postgis), a port (frost) or an entity type (ngsi_ld). Each table and each entity type names, by versioned CORE URN, its DataStructure; Model Forge records it as a datasink-element dependency edge. */
export const DataSinkSchema = z.discriminatedUnion('connectionType', [
  FrostDataSinkSchema,
  PostgisDataSinkSchema,
  NgsiLdDataSinkSchema,
])

// ── Inferred TypeScript types ──────────────────────────────────────────────

export type FrostDataSink = z.infer<typeof FrostDataSinkSchema>
export type PostgisTable = z.infer<typeof PostgisTableSchema>
export type PostgisDataSink = z.infer<typeof PostgisDataSinkSchema>
export type NgsiLdEntityType = z.infer<typeof NgsiLdEntityTypeSchema>
export type NgsiLdDataSink = z.infer<typeof NgsiLdDataSinkSchema>
export type DataSink = z.infer<typeof DataSinkSchema>
