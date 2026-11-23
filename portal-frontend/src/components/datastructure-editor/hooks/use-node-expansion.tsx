'use client'

import { createContext, ReactNode, useCallback, useContext, useMemo, useState } from 'react'

// Which nodes show only their header. UI state only, not part of the diagram.
interface NodeExpansionContextType {
  isNodeCollapsed: (nodeId: string) => boolean
  isAllCollapsed: (nodeIds: string[]) => boolean
  toggleNode: (nodeId: string) => void
  setAllCollapsed: (isCollapsed: boolean, nodeIds: string[]) => void
}

// Lets a node render without a provider: nothing is collapsed and toggling does nothing.
const NodeExpansionContext = createContext<NodeExpansionContextType>({
  isNodeCollapsed: () => false,
  isAllCollapsed: () => false,
  toggleNode: () => {},
  setAllCollapsed: () => {},
})

interface NodeExpansionProviderProps {
  children: ReactNode
}

export const NodeExpansionProvider = (props: NodeExpansionProviderProps) => {
  const { children } = props
  const [collapsedNodeIds, setCollapsedNodeIds] = useState<ReadonlySet<string>>(new Set())

  const isNodeCollapsed = useCallback((nodeId: string) => collapsedNodeIds.has(nodeId), [collapsedNodeIds])

  const isAllCollapsed = useCallback(
    (nodeIds: string[]) => nodeIds.length > 0 && nodeIds.every(nodeId => collapsedNodeIds.has(nodeId)),
    [collapsedNodeIds],
  )

  const toggleNode = useCallback((nodeId: string) => {
    setCollapsedNodeIds(previous => {
      const next = new Set(previous)
      if (next.has(nodeId)) {
        next.delete(nodeId)
      } else {
        next.add(nodeId)
      }
      return next
    })
  }, [])

  const setAllCollapsed = useCallback((isCollapsed: boolean, nodeIds: string[]) => {
    setCollapsedNodeIds(isCollapsed ? new Set(nodeIds) : new Set())
  }, [])

  const value = useMemo(
    () => ({ isNodeCollapsed, isAllCollapsed, toggleNode, setAllCollapsed }),
    [isNodeCollapsed, isAllCollapsed, toggleNode, setAllCollapsed],
  )

  return <NodeExpansionContext.Provider value={value}>{children}</NodeExpansionContext.Provider>
}

export const useNodeExpansion = () => useContext(NodeExpansionContext)
