'use client'

import { createContext, ReactNode, useContext, useMemo, useState } from 'react'

// Which nodes the canvas highlights. UI state only, not part of the diagram.
interface NodeHighlightContextType {
  highlightedNodeIds: ReadonlySet<string>
  setHighlightedNodeIds: (nodeIds: ReadonlySet<string>) => void
}

const NodeHighlightContext = createContext<NodeHighlightContextType>({
  highlightedNodeIds: new Set(),
  setHighlightedNodeIds: () => {},
})

interface NodeHighlightProviderProps {
  children: ReactNode
}

export const NodeHighlightProvider = (props: NodeHighlightProviderProps) => {
  const { children } = props
  const [highlightedNodeIds, setHighlightedNodeIds] = useState<ReadonlySet<string>>(new Set())
  const value = useMemo(() => ({ highlightedNodeIds, setHighlightedNodeIds }), [highlightedNodeIds])
  return <NodeHighlightContext.Provider value={value}>{children}</NodeHighlightContext.Provider>
}

export const useNodeHighlight = () => useContext(NodeHighlightContext)
