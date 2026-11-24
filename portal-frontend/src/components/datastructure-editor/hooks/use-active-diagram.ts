'use client'

import type { Connection } from '@xyflow/react'
import { createContext, useContext } from 'react'

import { createEmptyDiagram, getDiagramStats } from '../services/diagramService'
import type {
  DatastructureDiagram,
  DatastructureEdge,
  DatastructureElementUpdate,
  DatastructureNode,
  DiagramAction,
  NodeCreationContext,
} from '../types/diagram'
import type { Relationship, RelationshipType } from '../types/elements'

interface ActiveDiagramContextValue {
  // Current active diagram
  diagram: DatastructureDiagram
  stats: ReturnType<typeof getDiagramStats>
  isDirty: boolean

  // Selected elements
  selectedNode: DatastructureNode | undefined
  selectedEdge: DatastructureEdge | undefined

  // Actions
  dispatch: (action: DiagramAction) => void

  // Node operations
  addNode: (context: NodeCreationContext) => void
  updateNode: (nodeId: string, updates: DatastructureElementUpdate) => void
  /** Designates the node as the diagram's root (clearing any other flag); `null` clears it. */
  setRootNode: (nodeId: string | null) => void
  deleteNodes: (nodeIds: string[]) => void
  selectNode: (nodeId: string, isMultiSelect?: boolean) => void

  // Edge operations
  /** Returns the id of the new edge, or undefined if the connection is not valid. */
  addEdge: (connection: Connection) => string | undefined
  updateEdge: (edgeId: string, updates: Partial<Relationship>) => void
  /** Swaps source and target of the edge, if it stays a valid relationship that way. */
  reverseEdge: (edgeId: string) => void
  /** Changes the type of the relationship and keeps its reading direction, if that is allowed. */
  changeRelationshipType: (edgeId: string, type: RelationshipType) => void
  deleteEdges: (edgeIds: string[]) => void
  selectEdge: (edgeId: string, isMultiSelect?: boolean) => void
  /** Selects the edge and nothing else. */
  selectOnlyEdge: (edgeId: string) => void
  /** The edge drawn last, until another element is selected after it. */
  newEdgeId: string | null
  clearNewEdgeId: () => void

  // Selection operations
  clearSelection: () => void
  selectAll: () => void
  getSelectedNodes: () => DatastructureNode[]
  getSelectedEdges: () => DatastructureEdge[]
  deleteSelected: () => void

  // Validation
  validateConnection: (connection: Connection) => boolean

  // Session info
  activeSessionId: string | null
}

const ActiveDiagramContext = createContext<ActiveDiagramContextValue | null>(null)

export const useActiveDiagram = (): ActiveDiagramContextValue => {
  const context = useContext(ActiveDiagramContext)

  if (!context) {
    // Provide a fallback context for shared components when no provider exists
    const emptyDiagram = createEmptyDiagram()
    return {
      diagram: emptyDiagram,
      stats: getDiagramStats(emptyDiagram),
      isDirty: false,
      selectedNode: undefined,
      selectedEdge: undefined,
      dispatch: () => {},
      addNode: () => {},
      updateNode: () => {},
      setRootNode: () => {},
      deleteNodes: () => {},
      selectNode: () => {},
      addEdge: () => undefined,
      updateEdge: () => {},
      reverseEdge: () => {},
      changeRelationshipType: () => {},
      deleteEdges: () => {},
      selectEdge: () => {},
      selectOnlyEdge: () => {},
      newEdgeId: null,
      clearNewEdgeId: () => {},
      clearSelection: () => {},
      selectAll: () => {},
      getSelectedNodes: () => [],
      getSelectedEdges: () => [],
      deleteSelected: () => {},
      validateConnection: () => false,
      activeSessionId: null,
    }
  }

  return context
}

export const ActiveDiagramProvider = ActiveDiagramContext.Provider
