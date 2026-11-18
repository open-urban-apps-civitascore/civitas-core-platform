import { describe, expect, it } from 'vitest'

import type { MultiSessionState, SessionAction, UnloadedDiagramSession } from '../types/session'
import { createEmptySession, getLoadedActiveSession, isLoadedSession, sessionReducer } from './sessionService'

const unloadedSession: UnloadedDiagramSession = {
  id: 'version-1',
  name: 'Version 1.0.0',
  isLoaded: false,
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(0),
  created: new Date(0),
}

const stateWithUnloadedSession: MultiSessionState = {
  sessions: [unloadedSession],
  activeSessionId: unloadedSession.id,
}

describe('createEmptySession', () => {
  it('creates a loaded session', () => {
    expect(createEmptySession().isLoaded).toBe(true)
  })
})

describe('sessionReducer with an unloaded session', () => {
  const diagramActions: SessionAction[] = [
    {
      type: 'UPDATE_SESSION_DIAGRAM',
      payload: { sessionId: unloadedSession.id, diagram: createEmptySession().diagram },
    },
    { type: 'MARK_SESSION_DIRTY', payload: { sessionId: unloadedSession.id, dirtyField: 'model' } },
    { type: 'MARK_FIELD_CLEAN', payload: { sessionId: unloadedSession.id, dirtyField: 'model' } },
  ]

  it.each(diagramActions)('$type does not change the session', action => {
    const next = sessionReducer(stateWithUnloadedSession, action)

    expect(next.sessions[0]).toBe(unloadedSession)
  })

  it('UPDATE_SESSION_NAME changes only the name of the session', () => {
    const next = sessionReducer(stateWithUnloadedSession, {
      type: 'UPDATE_SESSION_NAME',
      payload: { sessionId: unloadedSession.id, name: 'Version 2.0.0' },
    })

    expect(next.sessions[0]).toMatchObject({ name: 'Version 2.0.0', isLoaded: false, isDirty: false })
    expect(next.sessions[0]).not.toHaveProperty('diagram')
  })
})

describe('getLoadedActiveSession', () => {
  it('returns null when the active session is not loaded', () => {
    expect(getLoadedActiveSession(stateWithUnloadedSession)).toBeNull()
    expect(isLoadedSession(unloadedSession)).toBe(false)
  })

  it('returns the active session when it is loaded', () => {
    const loadedSession = createEmptySession()
    const state: MultiSessionState = { sessions: [unloadedSession, loadedSession], activeSessionId: loadedSession.id }

    expect(getLoadedActiveSession(state)).toBe(loadedSession)
  })
})
