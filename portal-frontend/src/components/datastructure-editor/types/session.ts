import type { ReactNode } from 'react'

import type { DatastructureDiagram, DiagramAction } from './diagram'

export type DirtyField = 'modelName' | 'model' | 'description' | 'status'

// What the editor shows instead of the canvas while the active version cannot be edited yet.
export type ActiveSessionState = 'loading' | 'error' | 'noVersions'

interface DiagramSessionBase {
  id: string
  name: string
  // Shown as the tab label instead of `name`; `name` stays the accessible text.
  tabLabel?: ReactNode
  dirtyFields: Set<DirtyField>
  lastModified: Date
  created: Date
}

export interface LoadedDiagramSession extends DiagramSessionBase {
  isLoaded: true
  diagram: DatastructureDiagram
  isDirty: boolean
}

export interface UnloadedDiagramSession extends DiagramSessionBase {
  isLoaded: false
  isDirty: false
}

export type DiagramSession = LoadedDiagramSession | UnloadedDiagramSession

export interface MultiSessionState {
  sessions: DiagramSession[]
  activeSessionId: string | null
}

// The tab menu entry that removes a tab.
export interface RemoveTabAction {
  kind: 'delete' | 'discard'
  onSelect: () => void
}

export interface CreateSessionOptions {
  id?: string
  name?: string
  // The name of the model, separate from the tab label in `name`.
  modelName?: string
  isLoaded?: boolean
  index?: number
  shouldActivate?: boolean
}

// Redux-style actions following diagram.ts pattern
export type SessionAction =
  | { type: 'CREATE_SESSION'; payload: CreateSessionOptions & { id: string } }
  | { type: 'CLOSE_SESSION'; payload: { sessionId: string } }
  | { type: 'SET_SESSION'; payload: { sessionId: string; session: DiagramSession } }
  | { type: 'SWITCH_SESSION'; payload: { sessionId: string } }
  | { type: 'UPDATE_SESSION_NAME'; payload: { sessionId: string; name: string } }
  | { type: 'UPDATE_SESSION_DIAGRAM'; payload: { sessionId: string; diagram: DatastructureDiagram } }
  | { type: 'APPLY_DIAGRAM_ACTION'; payload: { sessionId: string; action: DiagramAction } }
  | { type: 'MARK_SESSION_DIRTY'; payload: { sessionId: string; dirtyField: DirtyField } }
  | { type: 'MARK_SESSION_CLEAN'; payload: { sessionId: string } }
  | { type: 'MARK_FIELD_CLEAN'; payload: { sessionId: string; dirtyField: DirtyField } }
  | { type: 'LOAD_SESSIONS'; payload: { sessions: DiagramSession[]; activeSessionId: string | null } }
  | { type: 'LOAD_SESSION'; payload: { session: LoadedDiagramSession } }
  | { type: 'REPLACE_SESSION'; payload: { sessionId: string; session: DiagramSession } }

// Hook interface with actions as functions (for ease of use)
export interface MultiSessionActions {
  createSession: (options?: CreateSessionOptions) => string
  closeSession: (sessionId: string) => void
  setSession: (sessionId: string, session: DiagramSession) => void
  switchToSession: (sessionId: string) => void
  updateSessionName: (sessionId: string, name: string) => void
  updateSessionDiagram: (sessionId: string, diagram: DatastructureDiagram) => void
  // Applies the action to the current diagram of the session, also for several actions in one tick.
  applyDiagramAction: (sessionId: string, action: DiagramAction) => void
  markSessionDirty: (sessionId: string, dirtyField: DirtyField) => void
  markSessionClean: (sessionId: string) => void
  markFieldClean: (sessionId: string, dirtyField: DirtyField) => void
  loadSession: (session: LoadedDiagramSession) => void
  replaceSession: (sessionId: string, session: DiagramSession) => void
  getActiveSession: () => DiagramSession | null
  getLoadedActiveSession: () => LoadedDiagramSession | null
  getAllSessions: () => DiagramSession[]
}

export interface UseMultiSessionReturn extends MultiSessionActions {
  sessions: DiagramSession[]
  activeSessionId: string | null
  activeSession: DiagramSession | null
}

// Why a version cannot be changed, when the editor shows a reason.
export type ReadOnlyReason = 'standard'
