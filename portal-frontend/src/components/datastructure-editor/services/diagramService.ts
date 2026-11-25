import {
  addEdge,
  applyEdgeChanges,
  applyNodeChanges,
  type Connection,
  type EdgeChange,
  type NodeChange,
} from '@xyflow/react'

import { NODE_DIMENSIONS } from '../constants/attributeTypes'
import type { DatastructureDiagram, DatastructureEdge, DatastructureNode, DiagramAction } from '../types/diagram'
import type { ElementType, Relationship, RelationshipType } from '../types/elements'
import { classifyStructuralEdge } from './containment'

const hasSemanticNodeChanges = (changes: NodeChange[]) =>
  changes.some(change => change.type !== 'select' && change.type !== 'dimensions')

const hasSemanticEdgeChanges = (changes: EdgeChange[]) => changes.some(change => change.type !== 'select')

// Placeholder name a new diagram and its session carry until the user names the model.
// The tab bar compares against it to show the placeholder instead of the literal.
export const DEFAULT_DIAGRAM_NAME = 'Untitled Diagram'

// Initial empty diagram state
export const createEmptyDiagram = (name = DEFAULT_DIAGRAM_NAME): DatastructureDiagram => ({
  id: crypto.randomUUID(),
  name,
  nodes: [],
  edges: [],
  lastModified: new Date(),
  isDirty: false,
})

const SIDE_HANDLE_IDS = new Set(['left', 'right'])

// An edge without side handles runs from the right handle of its target to the left handle of its source.
const withEdgeSideHandles = (edge: DatastructureEdge): DatastructureEdge => {
  const hasSideHandles = SIDE_HANDLE_IDS.has(edge.sourceHandle ?? '') && SIDE_HANDLE_IDS.has(edge.targetHandle ?? '')
  return hasSideHandles ? edge : { ...edge, sourceHandle: 'left', targetHandle: 'right' }
}

export const withSideHandles = (diagram: DatastructureDiagram): DatastructureDiagram => ({
  ...diagram,
  edges: diagram.edges.map(withEdgeSideHandles),
})

// Diagram reducer for state management
export const diagramReducer = (state: DatastructureDiagram, action: DiagramAction): DatastructureDiagram => {
  switch (action.type) {
    case 'SET_NODES':
      return {
        ...state,
        nodes: action.payload,
        lastModified: new Date(),
        isDirty: true,
      }

    case 'SET_EDGES':
      return {
        ...state,
        edges: action.payload,
        lastModified: new Date(),
        isDirty: true,
      }

    case 'NODE_CHANGES': {
      const areNodeChangesDirty = hasSemanticNodeChanges(action.payload)
      const updatedNodes = applyNodeChanges(action.payload, state.nodes) as DatastructureNode[]

      // Clean up orphaned edges when nodes are removed
      const hasRemovals = action.payload.some(change => change.type === 'remove')
      let updatedEdges = state.edges
      if (hasRemovals) {
        const nodeIds = new Set(updatedNodes.map(node => node.id))
        updatedEdges = state.edges.filter(edge => nodeIds.has(edge.source) && nodeIds.has(edge.target))
      }

      return {
        ...state,
        nodes: updatedNodes,
        edges: updatedEdges,
        lastModified: areNodeChangesDirty ? new Date() : state.lastModified,
        isDirty: areNodeChangesDirty ? true : state.isDirty,
      }
    }

    case 'EDGE_CHANGES': {
      const areEdgeChangesDirty = hasSemanticEdgeChanges(action.payload)
      return {
        ...state,
        edges: applyEdgeChanges(action.payload, state.edges) as DatastructureEdge[],
        lastModified: areEdgeChangesDirty ? new Date() : state.lastModified,
        isDirty: areEdgeChangesDirty ? true : state.isDirty,
      }
    }

    case 'ADD_EDGE':
      return {
        ...state,
        edges: addEdge(action.payload, state.edges),
        lastModified: new Date(),
        isDirty: true,
      }

    case 'ADD_NODE': {
      return {
        ...state,
        nodes: [...state.nodes, action.payload],
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'UPDATE_NODE': {
      const { id, updates } = action.payload
      return {
        ...state,
        nodes: state.nodes.map(node =>
          node.id === id
            ? {
                ...node,
                data: {
                  ...node.data,
                  element: { ...node.data.element, ...updates },
                  isDirty: true,
                },
              }
            : node,
        ) as DatastructureNode[],
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'SET_ROOT_NODE': {
      const { id } = action.payload
      return {
        ...state,
        nodes: state.nodes.map(node => {
          const shouldFlag = node.id === id
          const isFlagged = node.data.element.isRoot === true
          if (isFlagged === shouldFlag) return node
          return {
            ...node,
            data: {
              ...node.data,
              // `undefined` instead of `false` keeps the flag out of the persisted styles JSON.
              element: { ...node.data.element, isRoot: shouldFlag || undefined },
              isDirty: true,
            },
          }
        }) as DatastructureNode[],
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'UPDATE_EDGE': {
      const { id, updates } = action.payload
      return {
        ...state,
        edges: state.edges.map(edge =>
          edge.id === id
            ? {
                ...edge,
                type: updates.type || edge.type, // Update edge type for ReactFlow
                data: {
                  ...edge.data,
                  relationship: { ...edge.data.relationship, ...updates },
                  isDirty: true,
                },
              }
            : edge,
        ),
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'DELETE_NODES': {
      const nodesToDelete = new Set(action.payload)
      // Remove nodes and connected edges
      const remainingNodes = state.nodes.filter(node => !nodesToDelete.has(node.id))
      const remainingEdges = state.edges.filter(
        edge => !nodesToDelete.has(edge.source) && !nodesToDelete.has(edge.target),
      )

      return {
        ...state,
        nodes: remainingNodes,
        edges: remainingEdges,
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'DELETE_EDGES': {
      const edgesToDelete = new Set(action.payload)
      return {
        ...state,
        edges: state.edges.filter(edge => !edgesToDelete.has(edge.id)),
        lastModified: new Date(),
        isDirty: true,
      }
    }

    case 'SET_VIEWPORT':
      return {
        ...state,
        viewport: action.payload,
      }

    case 'MARK_CLEAN':
      return {
        ...state,
        isDirty: false,
      }

    case 'MERGE_STRUCTURE':
      return {
        ...state,
        nodes: [...state.nodes, ...action.payload.nodes],
        edges: [...state.edges, ...action.payload.edges.map(withEdgeSideHandles)],
        importedStructures: action.payload.importedStructures,
        lastModified: new Date(),
        isDirty: true,
      }

    case 'MARK_DIRTY':
      return {
        ...state,
        isDirty: true,
        lastModified: new Date(),
      }

    case 'LOAD_DIAGRAM':
      return {
        ...action.payload,
        isDirty: false,
      }

    case 'RESET_DIAGRAM':
      return createEmptyDiagram()

    default:
      return state
  }
}

// Helper functions for diagram operations

export const findNodeById = (diagram: DatastructureDiagram, nodeId: string): DatastructureNode | undefined => {
  return diagram.nodes.find(node => node.id === nodeId)
}

const NEW_NODE_OFFSET = 30

// Centred on the point, and moved down and right while another node starts at that place.
export const newNodePosition = (nodes: DatastructureNode[], center: { x: number; y: number }) => {
  let position = { x: center.x - NODE_DIMENSIONS.minWidth / 2, y: center.y - NODE_DIMENSIONS.minHeight / 2 }
  const isTaken = () =>
    nodes.some(
      node =>
        Math.abs(node.position.x - position.x) < NEW_NODE_OFFSET &&
        Math.abs(node.position.y - position.y) < NEW_NODE_OFFSET,
    )
  while (isTaken()) position = { x: position.x + NEW_NODE_OFFSET, y: position.y + NEW_NODE_OFFSET }
  return position
}

export const getSelectedNodes = (diagram: DatastructureDiagram): DatastructureNode[] => {
  return diagram.nodes.filter(node => node.selected)
}

export const getSelectedEdges = (diagram: DatastructureDiagram): DatastructureEdge[] => {
  return diagram.edges.filter(edge => edge.selected)
}

// Drops cardinality and role at both ends.
export const reversedEdge = (edge: DatastructureEdge): DatastructureEdge => {
  const {
    sourceMultiplicity: _sourceMultiplicity,
    sourceRole: _sourceRole,
    targetMultiplicity: _targetMultiplicity,
    targetRole: _targetRole,
    ...relationship
  } = edge.data.relationship
  return {
    ...edge,
    source: edge.target,
    target: edge.source,
    sourceHandle: edge.targetHandle,
    targetHandle: edge.sourceHandle,
    data: {
      ...edge.data,
      relationship: {
        ...relationship,
        source: relationship.target,
        target: relationship.source,
      },
      isDirty: true,
    },
  }
}

// The element a relationship is read from: the whole of a composition, else the source.
const readingStartOf = (relationship: Relationship): string =>
  classifyStructuralEdge(relationship)?.containerId ?? relationship.source

// Reverses the edge when the new type is read the other way round.
export const retypedEdge = (edge: DatastructureEdge, type: RelationshipType): DatastructureEdge => {
  const relationship = edge.data.relationship
  const retyped: DatastructureEdge = {
    ...edge,
    type,
    data: { ...edge.data, relationship: { ...relationship, type }, isDirty: true },
  }
  return readingStartOf(retyped.data.relationship) === readingStartOf(relationship) ? retyped : reversedEdge(retyped)
}

// Whether an edge other than the given one already runs from source to target.
const hasOtherEdgeBetween = (diagram: DatastructureDiagram, source: string, target: string, edgeId?: string) =>
  diagram.edges.some(edge => edge.id !== edgeId && edge.source === source && edge.target === target)

// Whether the edge would be a valid relationship of the given type.
export const canRetypeEdge = (
  diagram: DatastructureDiagram,
  edge: DatastructureEdge,
  type: RelationshipType,
): boolean => {
  const retyped = retypedEdge(edge, type)
  if (retyped.source === retyped.target && type !== 'composition') return false
  if (hasOtherEdgeBetween(diagram, retyped.source, retyped.target, edge.id)) return false
  const sourceType = findNodeById(diagram, retyped.source)?.data.element.type
  const targetType = findNodeById(diagram, retyped.target)?.data.element.type
  return !!sourceType && !!targetType && isRelationshipAllowedBetween(sourceType, targetType, type)
}

// Whether the edge would still be a valid relationship the other way round.
export const canReverseEdge = (diagram: DatastructureDiagram, edge: DatastructureEdge): boolean => {
  if (edge.source === edge.target) return false
  if (hasOtherEdgeBetween(diagram, edge.target, edge.source, edge.id)) return false
  const sourceType = findNodeById(diagram, edge.source)?.data.element.type
  const targetType = findNodeById(diagram, edge.target)?.data.element.type
  if (!sourceType || !targetType) return false
  return isRelationshipAllowedBetween(targetType, sourceType, edge.data.relationship.type)
}

export interface OutgoingRelationship {
  edgeId: string
  type: RelationshipType
  targetId: string
  targetName: string
  role?: string
}

// A composition starts at its container, every other relationship at its source.
const outgoingEnd = (relationship: Relationship, nodeId: string): { targetId: string; role?: string } | undefined => {
  const containment = classifyStructuralEdge(relationship)
  if (containment) {
    if (containment.containerId !== nodeId) return undefined
    return { targetId: containment.partId, role: containment.role }
  }
  if (relationship.source !== nodeId) return undefined
  return { targetId: relationship.target, role: relationship.targetRole }
}

export const getOutgoingRelationships = (diagram: DatastructureDiagram, nodeId: string): OutgoingRelationship[] =>
  diagram.edges.flatMap(edge => {
    const relationship = edge.data.relationship
    const outgoing = outgoingEnd(relationship, nodeId)
    if (!outgoing) return []
    const targetName = findNodeById(diagram, outgoing.targetId)?.data.element.name ?? outgoing.targetId
    return [{ edgeId: edge.id, type: relationship.type, ...outgoing, targetName }]
  })

// Validation helpers
export const validateConnection = (diagram: DatastructureDiagram, connection: Connection): boolean => {
  const { source, target } = connection

  // Check if nodes exist
  const sourceNode = findNodeById(diagram, source!)
  const targetNode = findNodeById(diagram, target!)

  if (!sourceNode || !targetNode) {
    return false
  }

  return !hasOtherEdgeBetween(diagram, source!, target!)
}

/**
 * Separate from {@link validateRelationshipConnection} so retyping an existing edge can reuse these
 * rules without the duplicate check, which would reject that edge as a duplicate of itself.
 */
export const isRelationshipAllowedBetween = (
  sourceType: ElementType,
  targetType: ElementType,
  relationshipType: string,
): boolean => {
  switch (relationshipType) {
    case 'inheritance':
      // Classes/abstract classes can inherit from classes/abstract classes
      // Interfaces can inherit from interfaces
      if (sourceType === 'interface') return targetType === 'interface'
      if (sourceType === 'class' || sourceType === 'abstractClass')
        return targetType === 'class' || targetType === 'abstractClass'
      return false

    case 'realization':
      // Classes and abstract classes can realize interfaces
      return (sourceType === 'class' || sourceType === 'abstractClass') && targetType === 'interface'

    case 'composition':
    case 'aggregation':
      // The "whole" sits at the edge target — that is where the diamond is drawn (markerEnd) and
      // what containment reads as the container. It must be a class or abstract class; the
      // "part" at the source can be any element, an enumeration included.
      return targetType === 'class' || targetType === 'abstractClass'

    case 'association':
    case 'dependency':
      return true

    default:
      return true
  }
}

export const validateRelationshipConnection = (
  diagram: DatastructureDiagram,
  connection: Connection,
  relationshipType: string,
): boolean => {
  if (!validateConnection(diagram, connection)) {
    return false
  }

  const sourceNode = findNodeById(diagram, connection.source!)
  const targetNode = findNodeById(diagram, connection.target!)

  if (!sourceNode || !targetNode) {
    return false
  }

  // A relation to itself is only a composition.
  if (connection.source === connection.target && relationshipType !== 'composition') {
    return false
  }

  return isRelationshipAllowedBetween(sourceNode.data.element.type, targetNode.data.element.type, relationshipType)
}

// Diagram statistics
export interface DiagramStats {
  nodeCount: number
  edgeCount: number
  elementTypes: Record<string, number>
  relationshipTypes: Record<string, number>
}

export const getDiagramStats = (diagram: DatastructureDiagram): DiagramStats => {
  const elementTypes: Record<string, number> = {}
  const relationshipTypes: Record<string, number> = {}

  // Count element types
  diagram.nodes.forEach(node => {
    const type = node.data.element.type
    elementTypes[type] = (elementTypes[type] || 0) + 1
  })

  // Count relationship types
  diagram.edges.forEach(edge => {
    const type = edge.data.relationship.type
    relationshipTypes[type] = (relationshipTypes[type] || 0) + 1
  })

  return {
    nodeCount: diagram.nodes.length,
    edgeCount: diagram.edges.length,
    elementTypes,
    relationshipTypes,
  }
}
