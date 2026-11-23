'use client'

import { createContext, ReactNode, useContext } from 'react'

// What the canvas needs from the layout for its import.
interface CanvasActions {
  onImportFileClick: () => void
}

const CanvasActionsContext = createContext<CanvasActions>({
  onImportFileClick: () => {},
})

interface CanvasActionsProviderProps extends CanvasActions {
  children: ReactNode
}

export const CanvasActionsProvider = (props: CanvasActionsProviderProps) => {
  const { children, onImportFileClick } = props

  return <CanvasActionsContext.Provider value={{ onImportFileClick }}>{children}</CanvasActionsContext.Provider>
}

export const useCanvasActions = () => useContext(CanvasActionsContext)
