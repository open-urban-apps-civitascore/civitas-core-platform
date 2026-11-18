import { describe, expect, it } from 'vitest'

import type { MultiSessionState, SessionAction, UnloadedDiagramSession } from '../types/session'
import {
  createEmptySession,
  createInitialSessionState,
  getLoadedActiveSession,
  isLoadedSession,
  sessionReducer,
} from './sessionService'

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

describe('sessionReducer UPDATE_SESSION_NAME', () => {
  it('changes the tab label and leaves the model name unchanged', () => {
    const session = createEmptySession('Model')
    const state: MultiSessionState = { sessions: [session], activeSessionId: session.id }

    const next = sessionReducer(state, {
      type: 'UPDATE_SESSION_NAME',
      payload: { sessionId: session.id, name: 'Version 1.0.0' },
    })

    const [renamed] = next.sessions
    expect(renamed.name).toBe('Version 1.0.0')
    expect(isLoadedSession(renamed) && renamed.diagram.name).toBe(session.diagram.name)
  })
})

describe('createInitialSessionState', () => {
  it('starts with one empty session by default', () => {
    const state = createInitialSessionState()

    expect(state.sessions).toHaveLength(1)
    expect(state.activeSessionId).toBe(state.sessions[0].id)
  })

  it('starts without a session when asked to', () => {
    expect(createInitialSessionState(undefined, true)).toEqual({ sessions: [], activeSessionId: null })
  })
})

describe('sessionReducer session actions by id', () => {
  const createUnloadedSession = (id: string): UnloadedDiagramSession => ({ ...unloadedSession, id, name: id })
  const first = createUnloadedSession('first')
  const second = createUnloadedSession('second')
  const state: MultiSessionState = { sessions: [first, second], activeSessionId: first.id }

  describe('ADD_SESSION', () => {
    it('adds the session at the end and keeps the active session', () => {
      const added = createUnloadedSession('added')

      const next = sessionReducer(state, { type: 'ADD_SESSION', payload: { session: added } })

      expect(next.sessions).toEqual([first, second, added])
      expect(next.activeSessionId).toBe(first.id)
    })

    it('adds the session at the index and activates it when asked to', () => {
      const added = createUnloadedSession('added')

      const next = sessionReducer(state, {
        type: 'ADD_SESSION',
        payload: { session: added, index: 0, shouldActivate: true },
      })

      expect(next.sessions).toEqual([added, first, second])
      expect(next.activeSessionId).toBe(added.id)
    })

    it('keeps the state when the id exists', () => {
      const next = sessionReducer(state, {
        type: 'ADD_SESSION',
        payload: { session: createUnloadedSession('second'), shouldActivate: true },
      })

      expect(next).toBe(state)
    })
  })

  describe('LOAD_SESSION', () => {
    it('replaces the session with the same id at its position', () => {
      const loaded = { ...createEmptySession('second'), id: second.id }

      const next = sessionReducer(state, { type: 'LOAD_SESSION', payload: { session: loaded } })

      expect(next.sessions).toEqual([first, loaded])
      expect(next.activeSessionId).toBe(first.id)
    })

    it('keeps the state for an unknown id', () => {
      const next = sessionReducer(state, { type: 'LOAD_SESSION', payload: { session: createEmptySession() } })

      expect(next).toBe(state)
    })
  })

  describe('REPLACE_SESSION', () => {
    it('puts the new session at the position of the old one and keeps it active', () => {
      const replacement = createUnloadedSession('server-id')

      const next = sessionReducer(state, {
        type: 'REPLACE_SESSION',
        payload: { sessionId: first.id, session: replacement },
      })

      expect(next.sessions).toEqual([replacement, second])
      expect(next.activeSessionId).toBe(replacement.id)
    })

    it('keeps the active session when an inactive one is replaced', () => {
      const replacement = createUnloadedSession('server-id')

      const next = sessionReducer(state, {
        type: 'REPLACE_SESSION',
        payload: { sessionId: second.id, session: replacement },
      })

      expect(next.sessions).toEqual([first, replacement])
      expect(next.activeSessionId).toBe(first.id)
    })

    it('keeps the state when the new id belongs to another session', () => {
      const next = sessionReducer(state, {
        type: 'REPLACE_SESSION',
        payload: { sessionId: first.id, session: createUnloadedSession('second') },
      })

      expect(next).toBe(state)
    })

    it('keeps the state for an unknown id', () => {
      const next = sessionReducer(state, {
        type: 'REPLACE_SESSION',
        payload: { sessionId: 'unknown', session: createUnloadedSession('server-id') },
      })

      expect(next).toBe(state)
    })
  })

  describe('REMOVE_SESSION', () => {
    it('removes an inactive session and keeps the active one', () => {
      const next = sessionReducer(state, { type: 'REMOVE_SESSION', payload: { sessionId: second.id } })

      expect(next.sessions).toEqual([first])
      expect(next.activeSessionId).toBe(first.id)
    })

    it('leaves no active session when the active one is removed', () => {
      const next = sessionReducer(state, { type: 'REMOVE_SESSION', payload: { sessionId: first.id } })

      expect(next.sessions).toEqual([second])
      expect(next.activeSessionId).toBeNull()
    })

    it('leaves no session when the last one is removed', () => {
      const onlySession: MultiSessionState = { sessions: [first], activeSessionId: first.id }

      const next = sessionReducer(onlySession, { type: 'REMOVE_SESSION', payload: { sessionId: first.id } })

      expect(next).toEqual({ sessions: [], activeSessionId: null })
    })

    it('keeps the state for an unknown id', () => {
      const next = sessionReducer(state, { type: 'REMOVE_SESSION', payload: { sessionId: 'unknown' } })

      expect(next).toBe(state)
    })
  })
})
