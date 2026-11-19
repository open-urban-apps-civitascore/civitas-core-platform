'use client'

import { useReactFlow } from '@xyflow/react'
import { useCallback } from 'react'

import type { DatastructureDiagram } from '../types/diagram'
import { useDatastructureDiagramCore, type UseDatastructureDiagramCoreReturn } from './use-datastructure-diagram-core'

export interface UseDatastructureDiagramReturn extends UseDatastructureDiagramCoreReturn {
  // Layout operations that require ReactFlow instance
  autoLayout: () => void
  fitView: () => void
}

export const useDatastructureDiagram = (initialDiagram?: DatastructureDiagram): UseDatastructureDiagramReturn => {
  // Use the core hook for all diagram logic
  const coreHook = useDatastructureDiagramCore(initialDiagram)

  // Access ReactFlow instance for layout operations
  const reactFlowInstance = useReactFlow()

  // Layout operations that require ReactFlow
  const autoLayout = useCallback(() => {
    // Use ReactFlow's built-in layout or implement custom logic
    reactFlowInstance.fitView({ padding: 0.2 })
  }, [reactFlowInstance])

  const fitView = useCallback(() => {
    reactFlowInstance.fitView({ padding: 0.1 })
  }, [reactFlowInstance])

  return {
    ...coreHook,
    // Override layout operations with ReactFlow-enabled versions
    autoLayout,
    fitView,
  }
}
