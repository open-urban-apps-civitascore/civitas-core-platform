/**
 * Payload Builder Service
 *
 * Assembles the complete PipelinePayload from a Pipeline graph for backend API submission.
 *
 * The backend is a thin shell that stores the pipeline `model` verbatim and never parses it;
 * Model Forge validates it against `pipeline.schema.json`. So the FRONTEND emits a clean, URN-native
 * CORE Pipeline document (nodes keyed by `kind` with `*Ref` URNs — no React-Flow `type`/`data`) and
 * validates its own payload with the generated zod schema before sending. `styles` still carries the
 * full React-Flow graph for editor round-tripping (the LOAD path hydrates from `styles`).
 *
 * A sink node no longer carries its own storage: the Dataset owns one Data storage per type, and the
 * sink references that storage (and, for PostGIS, one of its tables) by the node's type. So the
 * payload builders resolve the storage from the Dataset's `dataSinks` list rather than from node data.
 */

import type { MappingArtifactBody } from '@/app/services/api/mappings/clientRequests'
import { CONNECTOR_TYPES } from '@/const/connectors'
import { MappingDraftSchema, PipelineDraftSchema } from '@/generated/core'
import { type DataSink, DATASINK_TYPES, type DataSinkType } from '@/types/datasinks'
import { latestUrnOf } from '@/utils/coreUrn'
import { dataSinkOfType } from '@/utils/dataStorages'

import type {
  DataSourceNodeData,
  FrostNodeData,
  GeoPersistenceNodeData,
  NgsiLdNodeData,
  PipelineNodeData,
} from '../_types/nodes'
import {
  isCronNodeData,
  isDataSourceNodeData,
  isFrostNodeData,
  isGeoPersistenceNodeData,
  isMappingNodeData,
  isNgsiLdNodeData,
} from '../_types/nodes'
import type {
  CorePipelineEdge,
  CorePipelineModel,
  CorePipelineNode,
  CorePipelineNodeKind,
  Pipeline,
  PipelineNode,
  PipelineNodeType,
  PipelinePayload,
  PipelineStylesPayload,
} from '../_types/pipeline'
import { omitSelectedKey } from './pipelineService'

/** Maps the React-Flow node `type` to the CORE document `kind`. */
const KIND_BY_NODE_TYPE: Record<PipelineNodeType, CorePipelineNodeKind> = {
  dataSource: 'source',
  frost: 'sink',
  geoPersistence: 'sink',
  ngsiLd: 'sink',
  mapping: 'mapping',
  cron: 'cron',
  start: 'start',
  end: 'end',
}

/** Maps a sink node `type` to the Data storage type it writes into. */
const DATASINK_TYPE_BY_NODE_TYPE: Partial<Record<PipelineNodeType, DataSinkType>> = {
  frost: DATASINK_TYPES.FROST,
  geoPersistence: DATASINK_TYPES.POSTGIS,
  ngsiLd: DATASINK_TYPES.NGSI_LD,
}

/**
 * Thrown when the assembled CORE Pipeline document fails the generated schema. Carries the zod
 * issues (already logged to the console) so the caller can block the save and surface a toast.
 */
export class PipelineModelValidationError extends Error {
  constructor(public readonly issues: unknown) {
    super('Pipeline model failed CORE schema validation')
    this.name = 'PipelineModelValidationError'
  }
}

/**
 * Thrown when a mapping document (for the given node) fails the generated schema. Carries the zod
 * issues (already logged to the console) so the caller can block the save and surface a toast.
 */
export class MappingDocumentValidationError extends Error {
  constructor(
    public readonly nodeId: string,
    public readonly issues: unknown,
  ) {
    super('Mapping document failed CORE schema validation')
    this.name = 'MappingDocumentValidationError'
  }
}

/** Whether the node data belongs to a data sink node. */
const isDataSinkNodeData = (data: PipelineNodeData): data is FrostNodeData | GeoPersistenceNodeData | NgsiLdNodeData =>
  isFrostNodeData(data) || isGeoPersistenceNodeData(data) || isNgsiLdNodeData(data)

/**
 * Builds the clean, URN-native CORE Pipeline document (the payload `model`). References are read from
 * the Dataset's Data storages (resolved by the sink node's type) and from the per-node picks
 * (`tableId`, `port`, `entityTypeId`); they are omitted when a node is not yet configured — draft pipelines are valid,
 * refs are optional in the schema. `$schema`/`id` are intentionally left out (Model Forge stamps those).
 *
 * @param pipeline - The pipeline with nodes and edges
 * @param dataSinks - The Dataset's Data storages, used to resolve each sink's `sinkRef`
 */
export const buildPipelineModel = (pipeline: Pipeline, dataSinks: DataSink[]): CorePipelineModel => {
  const nodes: CorePipelineNode[] = pipeline.nodes.map(node => {
    const coreNode: CorePipelineNode = {
      id: node.id,
      kind: KIND_BY_NODE_TYPE[node.type],
      'x-ui-position': { x: node.position.x, y: node.position.y },
    }
    if (node.data.label) coreNode.label = node.data.label

    if (isDataSourceNodeData(node.data)) {
      if (node.data.configurationUrn) coreNode.sourceRef = latestUrnOf(node.data.configurationUrn)
      if (node.data.entityMetadata?.connector === CONNECTOR_TYPES.HTTP && node.data.apiCallId) {
        coreNode.apiCallId = node.data.apiCallId
      }
    } else if (isDataSinkNodeData(node.data)) {
      const sinkType = DATASINK_TYPE_BY_NODE_TYPE[node.type]
      const storage = sinkType ? dataSinkOfType(dataSinks, sinkType) : undefined
      if (storage?.configurationUrn) coreNode.sinkRef = latestUrnOf(storage.configurationUrn)
      if (isGeoPersistenceNodeData(node.data)) {
        if (node.data.tableId) coreNode.tableId = node.data.tableId
      } else if (isFrostNodeData(node.data)) {
        if (node.data.port) coreNode.port = node.data.port
        const elementUrn = mappingTargetElementBefore(pipeline, node.id)
        if (elementUrn) coreNode.element = elementUrn
      } else if (isNgsiLdNodeData(node.data)) {
        if (node.data.entityTypeId) coreNode.entityTypeId = node.data.entityTypeId
      }
    } else if (isMappingNodeData(node.data)) {
      if (node.data.mappingRef) coreNode.mappingRef = node.data.mappingRef
    } else if (isCronNodeData(node.data)) {
      if (node.data.cronExpression) coreNode.cronExpression = node.data.cronExpression
    }

    return coreNode
  })

  const edges: CorePipelineEdge[] = pipeline.edges.map(edge => {
    const coreEdge: CorePipelineEdge = { id: edge.id, source: edge.source, target: edge.target }
    if (edge.data?.label) coreEdge.label = edge.data.label
    return coreEdge
  })

  return { nodes, edges }
}

/**
 * Builds the complete PipelinePayload for backend API submission and validates the CORE `model`
 * against the generated schema before returning.
 *
 * @param pipeline - The pipeline with nodes and edges
 * @param dataSinks - The Dataset's Data storages, used to resolve `sinkRef` and `dataSinkIds`
 * @returns The payload ready to be sent to `POST /pipeline`
 * @throws PipelineModelValidationError when the assembled CORE document is not schema-valid
 */
export const buildPipelinePayload = (pipeline: Pipeline, dataSinks: DataSink[]): PipelinePayload => {
  // 1. styles — the full React-Flow graph for editor round-tripping (LOAD path hydrates from this).
  const styles: PipelineStylesPayload = {
    viewport: pipeline.viewport,
    nodePositions: Object.fromEntries(pipeline.nodes.map(node => [node.id, node.position])),
    ...omitSelectedKey(pipeline),
  }

  // 2. model — the clean, URN-native CORE Pipeline document; validate it before sending so the
  //    frontend guarantees a schema-valid payload to the (schema-agnostic) backend.
  const model = buildPipelineModel(pipeline, dataSinks)
  const parsed = PipelineDraftSchema.safeParse(model)
  if (!parsed.success) {
    console.error('Pipeline model failed CORE schema validation:', parsed.error.issues, model)
    throw new PipelineModelValidationError(parsed.error.issues)
  }

  // 3. FK wiring ids (portal GUIDs) — the backend uses these for foreign-key wiring.
  const dataSourceIds: string[] = pipeline.nodes
    .filter(n => isDataSourceNodeData(n.data) && n.data.entityId != null)
    .map(n => (n.data as DataSourceNodeData).entityId as string)

  // The sinks are the Dataset storages referenced by the sink nodes (one per type), deduplicated —
  // the backend wires exactly the set of storages named here.
  const dataSinkIds: string[] = [
    ...new Set(
      pipeline.nodes.flatMap(node => {
        const sinkType = DATASINK_TYPE_BY_NODE_TYPE[node.type]
        if (!sinkType) return []
        const storage = dataSinkOfType(dataSinks, sinkType)
        return storage ? [storage.id] : []
      }),
    ),
  ]

  return {
    name: pipeline.name,
    description: pipeline.description || '-',
    styles,
    model,
    dataSourceIds,
    dataSinkIds,
  }
}

/**
 * The versioned CORE URN of the target DataStructure of the last mapping feeding the given sink
 * node — a backward walk stopping at the first mapping it reaches. The URN comes from the mapping's
 * saved config (`mappingConfig.target`, the version's registry pin), which is exactly the
 * soft reference the backend sink stores (FROST `element`). The flow-shape validation only lets a
 * single linear path deploy, so on a valid graph exactly one final mapping exists; on an invalid
 * multi-branch canvas the pick is arbitrary but the deploy is blocked anyway.
 */
const mappingTargetElementBefore = (pipeline: Pipeline, sinkNodeId: string): string | null => {
  const incoming = new Map<string, string[]>()
  pipeline.edges.forEach(edge => {
    incoming.set(edge.target, [...(incoming.get(edge.target) ?? []), edge.source])
  })
  const nodesById = new Map(pipeline.nodes.map(node => [node.id, node]))

  const queue = [sinkNodeId]
  const visited = new Set(queue)
  while (queue.length > 0) {
    for (const previous of incoming.get(queue.shift() as string) ?? []) {
      if (visited.has(previous)) continue
      visited.add(previous)
      const node = nodesById.get(previous)
      if (node && isMappingNodeData(node.data)) {
        return node.data.mappingConfig?.target ?? null
      }
      queue.push(previous)
    }
  }
  return null
}

// ============================================================================
// Mapping artifact extraction (POST/PUT /v1/mappings)
// ============================================================================

/**
 * A mapping artifact to create/version for a single mapping node, extracted on save (before the
 * pipeline itself is saved). `logicalUrn` is present when the node was saved before — the caller then
 * PUT-versions that logical mapping instead of POSTing a new one.
 */
export interface MappingArtifactRequest {
  /** The pipeline node this mapping belongs to. */
  nodeId: string
  /** Prior logical URN (PUT-version) or undefined (POST a new mapping). */
  logicalUrn?: string
  /** The validated CORE Mapping document body to send. */
  body: MappingArtifactBody
}

/** A readable mapping title, e.g. `Source-to-Target`. */
const mappingTitle = (data: PipelineNodeData): string => {
  const source = (isMappingNodeData(data) && data.sourceName) || 'source'
  const target = (isMappingNodeData(data) && data.targetName) || 'target'
  return `${source}-to-${target}`
}

/**
 * Extracts the mapping artifacts to create/version from all configured mapping nodes and validates
 * each document against the generated schema before it is sent. A mapping node is "configured" once
 * it has both a source and target DataStructure URN; unconfigured nodes are skipped (no `mappingRef`).
 *
 * @throws MappingDocumentValidationError when a mapping document is not schema-valid
 */
export const buildMappingArtifacts = (pipeline: Pipeline): MappingArtifactRequest[] => {
  return pipeline.nodes.flatMap<MappingArtifactRequest>(node => {
    if (!isMappingNodeData(node.data)) return []
    const config = node.data.mappingConfig
    if (!config?.source || !config?.target) return []

    const body: MappingArtifactBody = {
      source: config.source,
      target: config.target,
      fields: config.fields,
      title: mappingTitle(node.data),
      positions: config.positions,
    }

    const parsed = MappingDraftSchema.safeParse(body)
    if (!parsed.success) {
      console.error('Mapping document failed CORE schema validation:', node.id, parsed.error.issues, body)
      throw new MappingDocumentValidationError(node.id, parsed.error.issues)
    }

    return [{ nodeId: node.id, logicalUrn: node.data.mappingLogicalUrn, body }]
  })
}

/**
 * Snapshot entry for a single mapping node: tracks both the logical URN and the artifact body.
 */
export interface MappingSnapshotEntry {
  /** The mapping's logical CORE URN at snapshot time, or null for nodes never saved */
  logicalUrn: string | null
  /** JSON-stringified artifact body */
  body: string
}

/**
 * Snapshot type for mapping change detection: maps nodeId → snapshot entry.
 */
export type MappingSnapshot = Record<string, MappingSnapshotEntry>

/**
 * Creates a snapshot of the current mapping artifacts for later change detection.
 * The snapshot stores the logical URN and a JSON string of the artifact body.
 */
export const createMappingSnapshot = (pipeline: Pipeline): MappingSnapshot => {
  const snapshot: MappingSnapshot = {}
  for (const { nodeId, logicalUrn, body } of buildMappingArtifacts(pipeline)) {
    snapshot[nodeId] = {
      logicalUrn: logicalUrn ?? null,
      body: JSON.stringify(body),
    }
  }
  return snapshot
}

/**
 * Checks whether a single mapping artifact body has changed compared to the saved snapshot.
 * Returns true if the mapping is new (not in snapshot) or its body differs.
 */
export const hasMappingChanged = (nodeId: string, body: MappingArtifactBody, snapshot: MappingSnapshot): boolean => {
  const entry = snapshot[nodeId]
  if (!entry) return true // new node, not in snapshot
  return JSON.stringify(body) !== entry.body
}

/**
 * Finds logical mapping URNs that were in the snapshot but whose node no longer exists in the
 * current pipeline. A node that was never saved carries no URN and has no artifact to delete.
 */
export const getRemovedMappingUrns = (pipeline: Pipeline, snapshot: MappingSnapshot): string[] => {
  const currentNodeIds = new Set(pipeline.nodes.map(n => n.id))
  return Object.entries(snapshot)
    .filter(([nodeId, entry]) => !currentNodeIds.has(nodeId) && entry.logicalUrn != null)
    .map(([, entry]) => entry.logicalUrn as string)
}

/**
 * Merges a partial data patch into a single node's data. Returns the updated pipeline. Used to stash
 * server-assigned URNs (mapping `mappingRef`/`mappingLogicalUrn`) back onto the node so they are
 * emitted in the CORE `model` and round-trip via `styles`.
 */
export const updateNodeData = (pipeline: Pipeline, nodeId: string, patch: Partial<PipelineNodeData>): Pipeline => {
  return {
    ...pipeline,
    nodes: pipeline.nodes.map(node =>
      node.id === nodeId ? ({ ...node, data: { ...node.data, ...patch } } as PipelineNode) : node,
    ),
  }
}
