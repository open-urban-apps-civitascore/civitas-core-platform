/**
 * Context Types for Pipeline Editor
 *
 * Defines the context value type for the active pipeline provider.
 *
 */

import type { Connection } from '@xyflow/react'

import type { DataSinkLocks, SinkLockReason } from '../_hooks/use-datasink-locks'
import type { NgsiLdDataStructureVersion, SharableNgsiLdStorage } from '../_services/ngsiLdService'
import type { PipelineReducerAction } from '../_services/pipelineService'
import type { ValidationResultWithNodeStatus } from '../_services/validationService'
import type { PipelineNodeData } from './nodes'
import type { NodeCreationContext, Pipeline, PipelineEdge, PipelineNode } from './pipeline'

// ============================================================================
// Active Pipeline Context
// ============================================================================

/**
 * Pipeline statistics.
 *
 */
export interface PipelineStats {
  nodeCount: number
  edgeCount: number
  hasStartNode: boolean
  hasEndNode: boolean
}

/**
 * Context value type for useActivePipeline.
 * Provides access to the active pipeline state and operations.
 *
 */
export interface ActivePipelineContextValue {
  // ===== State =====
  /** The current pipeline being edited */
  pipeline: Pipeline | null
  /** Pipeline statistics */
  stats: PipelineStats
  /** Whether the pipeline has unsaved changes */
  isDirty: boolean

  // ===== Selected Elements =====
  /** Currently selected node (first selected if multiple) */
  selectedNode: PipelineNode | null
  /** Currently selected edge (first selected if multiple) */
  selectedEdge: PipelineEdge | null

  // ===== Dispatch =====
  /** Dispatch function for pipeline actions */
  dispatch: (action: PipelineReducerAction) => void

  // ===== Node Operations =====
  /** Add a new node to the pipeline */
  addNode: (context: NodeCreationContext) => void
  /** Update a node's data */
  updateNode: (nodeId: string, updates: Partial<PipelineNodeData>) => void
  /** Delete multiple nodes by ID */
  deleteNodes: (nodeIds: string[]) => void
  /** Select a node (optionally multi-select) */
  selectNode: (nodeId: string, isMultiSelect?: boolean) => void

  // ===== Edge Operations =====
  /** Add a new edge/connection */
  addEdge: (connection: Connection) => void
  /** Delete multiple edges by ID */
  deleteEdges: (edgeIds: string[]) => void
  /** Select an edge (optionally multi-select) */
  selectEdge: (edgeId: string, isMultiSelect?: boolean) => void

  // ===== Selection Operations =====
  /** Clear all selections */
  clearSelection: () => void
  /** Get all selected nodes */
  getSelectedNodes: () => PipelineNode[]
  /** Get all selected edges */
  getSelectedEdges: () => PipelineEdge[]
  /** Delete all selected items */
  deleteSelected: () => void

  // ===== Validation =====
  /** Validate if a connection is allowed */
  validateConnection: (connection: Connection) => boolean
  /** Current validation result (null if not validated) */
  validationResult: ValidationResultWithNodeStatus | null
  /** Run pipeline validation and update state */
  runValidation: () => ValidationResultWithNodeStatus
  /** Clear validation state */
  clearValidation: () => void
  /** Name of the pipeline that already uses this table name in another node, or null */
  pipelineUsingTableName: (nodeId: string, tableName: string) => string | null
  /**
   * Name of the pipeline with another NGSI-LD storage node that uses this entity type with another
   * data structure version, or null. The same entity type with the same version is allowed (D5, D6).
   */
  pipelineWithOtherNgsiLdVersion: (
    nodeId: string,
    entityType: string,
    version: NgsiLdDataStructureVersion,
  ) => string | null
  /** The saved NGSI-LD Data storage of another pipeline that this new node can write into as well, or null */
  ngsiLdStorageToShare: (nodeId: string) => SharableNgsiLdStorage | null
  /** Names of the other pipelines that write into this saved NGSI-LD Data storage */
  pipelinesSharingNgsiLdStorage: (dataSinkId: string | undefined) => string[]
  /** Whether to show the validation panel in inspector (true after clicking validate) */
  shouldShowValidationPanel: boolean
  /** Hide the validation panel (called when user selects a node/edge) */
  hideValidationPanel: () => void
  /** Sessions whose last validation result has errors */
  sessionIdsWithErrors: ReadonlySet<string>

  // ===== Pipeline Operations =====
  /** Rename the active pipeline. Persisted on the next Save All, like any other edit. */
  renamePipeline: (newName: string) => void
  /** Delete the active pipeline from backend after a confirmation and remove its tab */
  deletePipeline: () => void
  /** Whether a delete operation is currently in progress */
  isDeleting: boolean
  /** Whether the pipelines and the data sink locks are being loaded from the backend */
  isLoadingEditor: boolean
  /** Save all dirty pipelines across all tabs. Returns true if all saves succeeded. */
  saveAllPipelines: () => Promise<boolean>
  /** Whether a save-all operation is currently in progress */
  isSavingAll: boolean
  /** Whether any session has unsaved changes */
  hasAnyDirtySession: boolean

  // ===== Data Sink Locks =====
  /** Locks of a saved data sink, looked up by its entityId */
  getSinkLocks: (entityId: string | undefined) => DataSinkLocks
  /** Why this data sink node must not be edited, or null when it may be */
  getSinkLockReason: (node: PipelineNode) => SinkLockReason | null
  /** Whether saving the active pipeline without these saved data sinks can delete stored data, a Layer or an API */
  canUnlinkDelete: (dataSinkIds: string[]) => boolean

  // ===== Session Info =====
  /** ID of the active session */
  activeSessionId: string | null
}

// ============================================================================
// Provider Props
// ============================================================================

/**
 * Props for PipelineEditorProvider component.
 *
 */
export interface PipelineEditorProviderProps {
  children: React.ReactNode
}
