'use client'

import type { Connection } from '@xyflow/react'
import { type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from 'react'

import { createDatastructureNode } from '../../constants/elementTemplates'
import { DEFAULT_RELATIONSHIP_TYPE } from '../../constants/relationshipTypes'
import { ActiveDiagramProvider } from '../../hooks/use-active-diagram'
import { InvalidNodeIdsProvider } from '../../hooks/use-invalid-node-ids'
import {
  canRetypeEdge,
  canReverseEdge,
  createEmptyDiagram,
  diagramReducer,
  getDiagramStats,
  getSelectedEdges,
  getSelectedNodes,
  retypedEdge,
  reversedEdge,
  validateRelationshipConnection,
} from '../../services/diagramService'
import { getNextElementName } from '../../services/elementNameService'
import type {
  DatastructureDiagram,
  DatastructureEdge,
  DatastructureElementUpdate,
  DiagramAction,
  NodeCreationContext,
} from '../../types/diagram'
import type { Relationship, RelationshipType } from '../../types/elements'
import type { UseMultiSessionReturn } from '../../types/session'

interface ActiveDiagramProviderComponentProps {
  children: ReactNode
  sessionManager: UseMultiSessionReturn
}

const EMPTY_DIAGRAM = createEmptyDiagram()

// The node where the drag starts becomes the edge target, the whole of a composition.
const toEdgeConnection = (connection: Connection): Connection => ({
  source: connection.target,
  target: connection.source,
  sourceHandle: connection.targetHandle,
  targetHandle: connection.sourceHandle,
})

const isSemanticDiagramChange = (action: DiagramAction): boolean => {
  if (action.type === 'MARK_CLEAN') return false
  if (action.type === 'NODE_CHANGES') {
    return action.payload.some(change => change.type !== 'select' && change.type !== 'dimensions')
  }
  if (action.type === 'EDGE_CHANGES') {
    return action.payload.some(change => change.type !== 'select')
  }
  return true
}

export const ActiveDiagramProviderComponent: React.FC<ActiveDiagramProviderComponentProps> = ({
  children,
  sessionManager,
}) => {
  const activeSession = sessionManager.getLoadedActiveSession()

  const diagram = activeSession?.diagram ?? EMPTY_DIAGRAM

  // Memoized values
  const selectedNode = useMemo(() => diagram.nodes.find(n => n.selected), [diagram.nodes])
  const selectedEdge = useMemo(() => diagram.edges.find(e => e.selected), [diagram.edges])
  const stats = useMemo(() => getDiagramStats(diagram), [diagram])

  // Helper to update diagram in session
  const updateDiagram = useCallback(
    (updater: (diagram: DatastructureDiagram) => DatastructureDiagram) => {
      if (!activeSession) return
      const updatedDiagram = updater(activeSession.diagram)
      sessionManager.updateSessionDiagram(activeSession.id, updatedDiagram)
      // Selection/viewport updates should not create model dirtiness.
      if (!activeSession.dirtyFields.has('model')) {
        sessionManager.markFieldClean(activeSession.id, 'model')
      }
    },
    [activeSession, sessionManager],
  )

  // Dispatch function that updates via session manager
  const dispatch = useCallback(
    (action: DiagramAction) => {
      if (!activeSession) return

      // Use the reducer to get the updated diagram
      const updatedDiagram = diagramReducer(activeSession.diagram, action)
      sessionManager.updateSessionDiagram(activeSession.id, updatedDiagram)

      if (isSemanticDiagramChange(action)) {
        sessionManager.markSessionDirty(activeSession.id, 'model')
      } else if (!activeSession.dirtyFields.has('model')) {
        sessionManager.markFieldClean(activeSession.id, 'model')
      }
    },
    [activeSession, sessionManager],
  )

  // Node operations
  const addNode = useCallback(
    (context: NodeCreationContext) => {
      const takenNames = diagram.nodes.map(node => node.data.element.name)
      const name = context.name ?? getNextElementName(context.elementType, takenNames)
      const newNode = createDatastructureNode(context.elementType, context.position, name)
      dispatch({ type: 'ADD_NODE', payload: newNode })
    },
    [diagram.nodes, dispatch],
  )

  const updateNode = useCallback(
    (nodeId: string, updates: DatastructureElementUpdate) => {
      dispatch({ type: 'UPDATE_NODE', payload: { id: nodeId, updates } })
    },
    [dispatch],
  )

  const setRootNode = useCallback(
    (nodeId: string | null) => {
      dispatch({ type: 'SET_ROOT_NODE', payload: { id: nodeId } })
    },
    [dispatch],
  )

  const deleteNodes = useCallback(
    (nodeIds: string[]) => {
      dispatch({ type: 'DELETE_NODES', payload: nodeIds })
    },
    [dispatch],
  )

  const selectNode = useCallback(
    (nodeId: string, isMultiSelect = false) => {
      updateDiagram(diagram => ({
        ...diagram,
        nodes: diagram.nodes.map(node => ({
          ...node,
          selected: isMultiSelect ? (node.id === nodeId ? !node.selected : node.selected) : node.id === nodeId,
        })),
        edges: isMultiSelect ? diagram.edges : diagram.edges.map(edge => ({ ...edge, selected: false })),
      }))
    },
    [updateDiagram],
  )

  // Edge operations
  const [newEdgeId, setNewEdgeId] = useState<string | null>(null)
  const hasNewEdgeBeenSelected = useRef(false)
  const clearNewEdgeId = useCallback(() => setNewEdgeId(null), [])

  // The new edge stays new until something else is selected after it.
  useEffect(() => {
    if (newEdgeId === null) return
    if (selectedEdge?.id === newEdgeId && !selectedNode) {
      hasNewEdgeBeenSelected.current = true
    } else if (hasNewEdgeBeenSelected.current) {
      setNewEdgeId(null)
    }
  }, [newEdgeId, selectedEdge, selectedNode])

  // Clears the new edge when another version is shown.
  useEffect(() => {
    setNewEdgeId(null)
  }, [sessionManager.activeSessionId])

  const selectOnlyEdge = useCallback(
    (edgeId: string) => {
      updateDiagram(diagram => ({
        ...diagram,
        edges: diagram.edges.map(edge => ({ ...edge, selected: edge.id === edgeId })),
        nodes: diagram.nodes.map(node => ({ ...node, selected: false })),
      }))
    },
    [updateDiagram],
  )

  const addEdge = useCallback(
    (drawnConnection: Connection) => {
      const edgeType = DEFAULT_RELATIONSHIP_TYPE
      const connection = toEdgeConnection(drawnConnection)
      if (!validateRelationshipConnection(diagram, connection, edgeType)) return undefined
      const newEdge: DatastructureEdge = {
        id: crypto.randomUUID(),
        type: edgeType,
        source: connection.source,
        target: connection.target,
        sourceHandle: connection.sourceHandle,
        targetHandle: connection.targetHandle,
        data: {
          relationship: {
            id: crypto.randomUUID(),
            type: edgeType,
            source: connection.source,
            target: connection.target,
            ...(connection.source === connection.target ? { sourceMultiplicity: '0..1' } : {}),
          },
          label: '',
          isSelected: false,
          isDirty: true,
        },
      }

      dispatch({ type: 'SET_EDGES', payload: [...diagram.edges, newEdge] })
      hasNewEdgeBeenSelected.current = false
      setNewEdgeId(newEdge.id)
      return newEdge.id
    },
    [diagram, dispatch],
  )

  const updateEdge = useCallback(
    (edgeId: string, updates: Partial<Relationship>) => {
      dispatch({ type: 'UPDATE_EDGE', payload: { id: edgeId, updates } })
    },
    [dispatch],
  )

  const reverseEdge = useCallback(
    (edgeId: string) => {
      const edge = diagram.edges.find(candidate => candidate.id === edgeId)
      if (!edge || !canReverseEdge(diagram, edge)) return
      dispatch({
        type: 'SET_EDGES',
        payload: diagram.edges.map(candidate => (candidate.id === edgeId ? reversedEdge(candidate) : candidate)),
      })
    },
    [diagram, dispatch],
  )

  const changeRelationshipType = useCallback(
    (edgeId: string, type: RelationshipType) => {
      const edge = diagram.edges.find(candidate => candidate.id === edgeId)
      if (!edge || !canRetypeEdge(diagram, edge, type)) return
      dispatch({
        type: 'SET_EDGES',
        payload: diagram.edges.map(candidate => (candidate.id === edgeId ? retypedEdge(candidate, type) : candidate)),
      })
    },
    [diagram, dispatch],
  )

  const deleteEdges = useCallback(
    (edgeIds: string[]) => {
      dispatch({ type: 'DELETE_EDGES', payload: edgeIds })
    },
    [dispatch],
  )

  const selectEdge = useCallback(
    (edgeId: string, isMultiSelect = false) => {
      updateDiagram(diagram => ({
        ...diagram,
        edges: diagram.edges.map(edge => ({
          ...edge,
          selected: isMultiSelect ? (edge.id === edgeId ? !edge.selected : edge.selected) : edge.id === edgeId,
        })),
        nodes: isMultiSelect ? diagram.nodes : diagram.nodes.map(node => ({ ...node, selected: false })),
      }))
    },
    [updateDiagram],
  )

  // Selection operations
  const clearSelection = useCallback(() => {
    updateDiagram(diagram => ({
      ...diagram,
      nodes: diagram.nodes.map(node => ({ ...node, selected: false })),
      edges: diagram.edges.map(edge => ({ ...edge, selected: false })),
    }))
  }, [updateDiagram])

  const selectAll = useCallback(() => {
    updateDiagram(diagram => ({
      ...diagram,
      nodes: diagram.nodes.map(node => ({ ...node, selected: true })),
      edges: diagram.edges.map(edge => ({ ...edge, selected: true })),
    }))
  }, [updateDiagram])

  const getSelectedNodesCallback = useCallback(() => getSelectedNodes(diagram), [diagram])
  const getSelectedEdgesCallback = useCallback(() => getSelectedEdges(diagram), [diagram])

  const deleteSelected = useCallback(() => {
    const selectedNodeIds = getSelectedNodes(diagram).map(node => node.id)
    const selectedEdgeIds = getSelectedEdges(diagram).map(edge => edge.id)

    if (selectedNodeIds.length > 0) {
      deleteNodes(selectedNodeIds)
    }
    if (selectedEdgeIds.length > 0) {
      deleteEdges(selectedEdgeIds)
    }
  }, [diagram, deleteNodes, deleteEdges])

  const validateConnectionCallback = useCallback(
    (drawnConnection: Connection) =>
      validateRelationshipConnection(diagram, toEdgeConnection(drawnConnection), DEFAULT_RELATIONSHIP_TYPE),
    [diagram],
  )

  const contextValue = useMemo(
    () => ({
      // State
      diagram,
      stats,
      isDirty: diagram.isDirty,

      // Selected elements
      selectedNode,
      selectedEdge,

      // Actions
      dispatch,

      // Node operations
      addNode,
      updateNode,
      setRootNode,
      deleteNodes,
      selectNode,

      // Edge operations
      addEdge,
      updateEdge,
      reverseEdge,
      changeRelationshipType,
      deleteEdges,
      selectEdge,
      selectOnlyEdge,
      newEdgeId,
      clearNewEdgeId,

      // Selection operations
      clearSelection,
      selectAll,
      getSelectedNodes: getSelectedNodesCallback,
      getSelectedEdges: getSelectedEdgesCallback,
      deleteSelected,

      // Validation
      validateConnection: validateConnectionCallback,

      // Session info
      activeSessionId: activeSession?.id || null,
    }),
    [
      diagram,
      stats,
      selectedNode,
      selectedEdge,
      dispatch,
      addNode,
      updateNode,
      setRootNode,
      deleteNodes,
      selectNode,
      addEdge,
      updateEdge,
      reverseEdge,
      changeRelationshipType,
      deleteEdges,
      selectEdge,
      selectOnlyEdge,
      newEdgeId,
      clearNewEdgeId,
      clearSelection,
      selectAll,
      getSelectedNodesCallback,
      getSelectedEdgesCallback,
      deleteSelected,
      validateConnectionCallback,
      activeSession?.id,
    ],
  )

  return (
    <ActiveDiagramProvider value={contextValue}>
      <InvalidNodeIdsProvider nodes={diagram.nodes}>{children}</InvalidNodeIdsProvider>
    </ActiveDiagramProvider>
  )
}
