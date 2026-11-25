'use client'

import { createContext, Dispatch, ReactNode, SetStateAction, useCallback, useContext, useMemo, useState } from 'react'

// Which nodes show only their header and which containers hide their parts. UI state only, not part of the diagram.
interface NodeExpansionContextType {
  isNodeCollapsed: (nodeId: string) => boolean
  isAllCollapsed: (nodeIds: string[]) => boolean
  toggleNode: (nodeId: string) => void
  setAllCollapsed: (isCollapsed: boolean, nodeIds: string[]) => void
  isBranchCollapsed: (containerId: string) => boolean
  areAllBranchesCollapsed: (containerIds: string[]) => boolean
  toggleBranch: (containerId: string) => void
  expandBranches: (containerIds: string[]) => void
  setAllBranchesCollapsed: (isCollapsed: boolean, containerIds: string[]) => void
  collapsedBranchIds: ReadonlySet<string>
}

// Lets a node render without a provider: nothing is collapsed and toggling does nothing.
const NodeExpansionContext = createContext<NodeExpansionContextType>({
  isNodeCollapsed: () => false,
  isAllCollapsed: () => false,
  toggleNode: () => {},
  setAllCollapsed: () => {},
  isBranchCollapsed: () => false,
  areAllBranchesCollapsed: () => false,
  toggleBranch: () => {},
  expandBranches: () => {},
  setAllBranchesCollapsed: () => {},
  collapsedBranchIds: new Set(),
})

type IdSetState = [ReadonlySet<string>, Dispatch<SetStateAction<ReadonlySet<string>>>]

const useCollapsedIds = ([collapsedIds, setCollapsedIds]: IdSetState) => {
  const isCollapsed = useCallback((id: string) => collapsedIds.has(id), [collapsedIds])

  const areAllCollapsed = useCallback(
    (ids: string[]) => ids.length > 0 && ids.every(id => collapsedIds.has(id)),
    [collapsedIds],
  )

  const toggle = useCallback(
    (id: string) => {
      setCollapsedIds(previous => {
        const next = new Set(previous)
        if (next.has(id)) {
          next.delete(id)
        } else {
          next.add(id)
        }
        return next
      })
    },
    [setCollapsedIds],
  )

  const expand = useCallback(
    (ids: string[]) =>
      setCollapsedIds(previous => {
        const next = new Set(previous)
        ids.forEach(id => next.delete(id))
        return next
      }),
    [setCollapsedIds],
  )

  const setAll = useCallback(
    (shouldCollapse: boolean, ids: string[]) => setCollapsedIds(shouldCollapse ? new Set(ids) : new Set()),
    [setCollapsedIds],
  )

  return useMemo(
    () => ({ isCollapsed, areAllCollapsed, toggle, expand, setAll }),
    [isCollapsed, areAllCollapsed, toggle, expand, setAll],
  )
}

interface NodeExpansionProviderProps {
  children: ReactNode
}

export const NodeExpansionProvider = (props: NodeExpansionProviderProps) => {
  const { children } = props
  const collapsedNodes = useCollapsedIds(useState<ReadonlySet<string>>(new Set()))
  const branchState = useState<ReadonlySet<string>>(new Set())
  const collapsedBranches = useCollapsedIds(branchState)
  const [collapsedBranchIds] = branchState

  const value = useMemo(
    () => ({
      isNodeCollapsed: collapsedNodes.isCollapsed,
      isAllCollapsed: collapsedNodes.areAllCollapsed,
      toggleNode: collapsedNodes.toggle,
      setAllCollapsed: collapsedNodes.setAll,
      isBranchCollapsed: collapsedBranches.isCollapsed,
      areAllBranchesCollapsed: collapsedBranches.areAllCollapsed,
      toggleBranch: collapsedBranches.toggle,
      expandBranches: collapsedBranches.expand,
      setAllBranchesCollapsed: collapsedBranches.setAll,
      collapsedBranchIds,
    }),
    [collapsedNodes, collapsedBranches, collapsedBranchIds],
  )

  return <NodeExpansionContext.Provider value={value}>{children}</NodeExpansionContext.Provider>
}

export const useNodeExpansion = () => useContext(NodeExpansionContext)
