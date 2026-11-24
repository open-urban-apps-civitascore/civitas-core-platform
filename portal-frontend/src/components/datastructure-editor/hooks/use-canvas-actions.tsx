'use client'

import { createContext, ReactNode, useContext } from 'react'

import type { DatastructureDiagram, MergeStructurePayload } from '../types/diagram'

// What the canvas needs from the layout for its import.
interface CanvasActions {
  onImportFileClick: () => void
  getSessionDiagram: (sessionId: string) => DatastructureDiagram | null
  // False when the session is no longer open or read-only.
  mergeStructureIntoSession: (sessionId: string, payload: MergeStructurePayload) => boolean
}

const NO_CANVAS_ACTIONS: CanvasActions = {
  onImportFileClick: () => {},
  getSessionDiagram: () => null,
  mergeStructureIntoSession: () => false,
}

const CanvasActionsContext = createContext<CanvasActions>(NO_CANVAS_ACTIONS)

type CanvasActionsProviderProps = Pick<CanvasActions, 'onImportFileClick'> &
  Partial<CanvasActions> & {
    children: ReactNode
  }

export const CanvasActionsProvider = (props: CanvasActionsProviderProps) => {
  const {
    children,
    onImportFileClick,
    getSessionDiagram = NO_CANVAS_ACTIONS.getSessionDiagram,
    mergeStructureIntoSession = NO_CANVAS_ACTIONS.mergeStructureIntoSession,
  } = props

  return (
    <CanvasActionsContext.Provider value={{ onImportFileClick, getSessionDiagram, mergeStructureIntoSession }}>
      {children}
    </CanvasActionsContext.Provider>
  )
}

export const useCanvasActions = () => useContext(CanvasActionsContext)
