import type { Connection, Edge, EdgeChange, Node, NodeChange } from '@xyflow/react'

import type { DatastructureElement, ElementType, Relationship, RelationshipType } from './elements'

// Omit that distributes over the DatastructureElement union — a plain Omit would collapse it to the common
// keys and lose variant-specific fields (literals, attributes, …).
type DistributiveOmit<T, K extends PropertyKey> = T extends unknown ? Omit<T, K> : never

/**
 * Per-node element update. `isRoot` is excluded so the radio invariant (at most one flag
 * diagram-wide) has exactly one writer by construction: the SET_ROOT_NODE action.
 */
export type DatastructureElementUpdate = Partial<DistributiveOmit<DatastructureElement, 'isRoot'>>

// Node data
export interface DatastructureNodeData extends Record<string, unknown> {
  element: DatastructureElement
  label: string
  isSelected?: boolean
  isDirty?: boolean // Has unsaved changes
  // Only on the canvas: whether the element contains parts, and how many of them are hidden.
  hasBranch?: boolean
  hiddenBranchCount?: number
  // The collapsed containers that hide parts of this expanded node.
  hidingBranchIds?: string[]
}

// Edge data
export interface DatastructureEdgeData extends Record<string, unknown> {
  relationship: Relationship
  label?: string
  isSelected?: boolean
  isDirty?: boolean
}

// Extended ReactFlow Node with element data
export interface DatastructureNode extends Node<DatastructureNodeData, ElementType> {
  type: ElementType
  data: DatastructureNodeData
}

// Extended ReactFlow Edge with relationship data
export interface DatastructureEdge extends Edge<DatastructureEdgeData, RelationshipType> {
  type: RelationshipType
  data: DatastructureEdgeData
}

/**
 * A structure of the platform that was loaded into this diagram, pinned at the version it had.
 * A later version of that structure leaves the diagram untouched, which is why the version is kept
 * rather than the identity alone.
 */
export interface ImportedStructureRef {
  urn: string
  name: string
}

// Diagram state
export interface DatastructureDiagram {
  id: string
  name: string
  description?: string
  nodes: DatastructureNode[]
  edges: DatastructureEdge[]
  viewport?: {
    x: number
    y: number
    zoom: number
  }
  lastModified: Date
  isDirty: boolean
  /** The published structures loaded into this diagram, in the order they were loaded. */
  importedStructures?: ImportedStructureRef[]
}

// Diagram operations
export type DiagramAction =
  | { type: 'SET_NODES'; payload: DatastructureNode[] }
  | { type: 'SET_EDGES'; payload: DatastructureEdge[] }
  | { type: 'NODE_CHANGES'; payload: NodeChange[] }
  | { type: 'EDGE_CHANGES'; payload: EdgeChange[] }
  | { type: 'ADD_EDGE'; payload: Connection }
  | { type: 'ADD_NODE'; payload: DatastructureNode }
  | { type: 'UPDATE_NODE'; payload: { id: string; updates: DatastructureElementUpdate } }
  // Root designation is radio-semantic (at most one flag diagram-wide), so it is one atomic
  // action instead of per-node updates; `id: null` clears the designation entirely.
  | { type: 'SET_ROOT_NODE'; payload: { id: string | null } }
  | { type: 'UPDATE_EDGE'; payload: { id: string; updates: Partial<Relationship> } }
  | { type: 'DELETE_NODES'; payload: string[] }
  | { type: 'DELETE_EDGES'; payload: string[] }
  | { type: 'SET_VIEWPORT'; payload: { x: number; y: number; zoom: number } }
  // The classes of an imported file added beside the existing ones. Atomic on purpose: the provider recomputes
  // every dispatch from the diagram of the current render, so a sequence of actions inside one
  // handler would have the last one overwrite the ones before it.
  | {
      type: 'MERGE_STRUCTURE'
      payload: { nodes: DatastructureNode[]; edges: DatastructureEdge[]; importedStructures: ImportedStructureRef[] }
    }
  | { type: 'MARK_CLEAN' }
  | { type: 'MARK_DIRTY' }
  | { type: 'LOAD_DIAGRAM'; payload: DatastructureDiagram }
  | { type: 'RESET_DIAGRAM' }

export type MergeStructurePayload = Extract<DiagramAction, { type: 'MERGE_STRUCTURE' }>['payload']

// Node creation context
export interface NodeCreationContext {
  elementType: ElementType
  position: { x: number; y: number }
  name?: string
}
