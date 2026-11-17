'use client'

import { createContext, useContext } from 'react'

import { createEmptyDiagram } from '../services/diagramService'
import type { UseDatastructureDiagramCoreReturn } from './use-datastructure-diagram-core'

// Context for sharing diagram state between components
const DatastructureDiagramContext = createContext<UseDatastructureDiagramCoreReturn | null>(null)

// Hook to consume the shared diagram state
export const useDatastructureDiagram = (): UseDatastructureDiagramCoreReturn => {
  const context = useContext(DatastructureDiagramContext)

  if (!context) {
    // Provide a fallback context for shared components when no provider exists
    // This allows components like ElementPalette to function without being inside a specific session
    const emptyDiagram = createEmptyDiagram()
    return {
      diagram: emptyDiagram,
      stats: {
        nodeCount: 0,
        edgeCount: 0,
        elementTypes: {},
        relationshipTypes: {},
      },
      isDirty: false,
      activeRelationshipType: null,
      dispatch: () => {},
      addNode: () => {},
      updateNode: () => {},
      deleteNodes: () => {},
      selectNode: () => {},
      addEdge: () => {},
      updateEdge: () => {},
      deleteEdges: () => {},
      selectEdge: () => {},
      setActiveRelationshipType: () => {},
      clearSelection: () => {},
      selectAll: () => {},
      getSelectedNodes: () => [],
      getSelectedEdges: () => [],
      deleteSelected: () => {},
      loadDiagram: () => {},
      resetDiagram: () => {},
      markClean: () => {},
      markDirty: () => {},
      validateConnection: () => false,
    }
  }

  return context
}

// Export the context provider for direct use
export const DatastructureDiagramContextProvider = DatastructureDiagramContext.Provider
