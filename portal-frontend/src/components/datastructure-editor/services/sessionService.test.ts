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

  it('takes the name and the id', () => {
    expect(createEmptySession({ name: 'Model', id: 'session-1' })).toMatchObject({ name: 'Model', id: 'session-1' })
  })

  it('sets the tab label and the model name separately', () => {
    const session = createEmptySession({ name: 'Draft', modelName: 'Stations' })

    expect(session.name).toBe('Draft')
    expect(session.diagram.name).toBe('Stations')
  })
})

describe('sessionReducer with an unloaded session', () => {
  const diagramActions: SessionAction[] = [
    {
      type: 'UPDATE_SESSION_DIAGRAM',
      payload: { sessionId: unloadedSession.id, diagram: createEmptySession().diagram },
    },
    {
      type: 'APPLY_DIAGRAM_ACTION',
      payload: { sessionId: unloadedSession.id, action: { type: 'SET_NODES', payload: [] } },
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

describe('sessionReducer APPLY_DIAGRAM_ACTION', () => {
  it('applies two actions in a row to the diagram of the session and marks it as changed', () => {
    const session = createEmptySession({ id: 's1' })
    const node = (id: string) =>
      ({ id, type: 'class', position: { x: 0, y: 0 }, data: { element: { id, name: id, type: 'class' } } }) as never
    const state: MultiSessionState = { sessions: [session], activeSessionId: 's1' }

    const afterFirst = sessionReducer(state, {
      type: 'APPLY_DIAGRAM_ACTION',
      payload: { sessionId: 's1', action: { type: 'ADD_NODE', payload: node('a') } },
    })
    const afterSecond = sessionReducer(afterFirst, {
      type: 'APPLY_DIAGRAM_ACTION',
      payload: { sessionId: 's1', action: { type: 'ADD_NODE', payload: node('b') } },
    })

    const changed = getLoadedActiveSession(afterSecond)
    expect(changed?.diagram.nodes.map(each => each.id)).toEqual(['a', 'b'])
    expect(changed?.isDirty).toBe(true)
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
    const session = createEmptySession({ name: 'Model' })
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

  describe('CREATE_SESSION', () => {
    it('adds a loaded empty session at the end and activates it without options', () => {
      const next = sessionReducer(state, { type: 'CREATE_SESSION', payload: { id: 'created' } })

      expect(next.sessions.map(({ id }) => id)).toEqual([first.id, second.id, 'created'])
      expect(next.sessions[2]).toMatchObject({ isLoaded: true, isDirty: false })
      expect(next.activeSessionId).toBe('created')
    })

    it('gives a new session the model name separate from its tab label', () => {
      const next = sessionReducer(state, {
        type: 'CREATE_SESSION',
        payload: { id: 'created', name: 'Draft', modelName: 'Stations' },
      })

      const created = next.sessions.find(({ id }) => id === 'created')
      expect(created).toMatchObject({ name: 'Draft', isLoaded: true, diagram: { name: 'Stations' } })
    })

    it('adds the session with its name at the index and keeps the active session when asked to', () => {
      const next = sessionReducer(state, {
        type: 'CREATE_SESSION',
        payload: { id: 'created', name: 'Version 3.0.0', index: 1, shouldActivate: false },
      })

      expect(next.sessions.map(({ id }) => id)).toEqual([first.id, 'created', second.id])
      expect(next.sessions[1].name).toBe('Version 3.0.0')
      expect(next.activeSessionId).toBe(first.id)
    })

    it('adds an unloaded session without a diagram', () => {
      const next = sessionReducer(state, {
        type: 'CREATE_SESSION',
        payload: { id: 'created', name: 'Version 3.0.0', isLoaded: false },
      })

      expect(next.sessions[2]).toMatchObject({ id: 'created', isLoaded: false, isDirty: false })
      expect(next.sessions[2]).not.toHaveProperty('diagram')
    })

    it('keeps the state when the id exists', () => {
      const next = sessionReducer(state, { type: 'CREATE_SESSION', payload: { id: second.id } })

      expect(next).toBe(state)
    })
  })

  describe('LOAD_SESSION', () => {
    it('replaces the session with the same id at its position', () => {
      const loaded = createEmptySession({ name: 'second', id: second.id })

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

  describe('CLOSE_SESSION', () => {
    const third = createUnloadedSession('third')
    const threeSessions = (activeSessionId: string): MultiSessionState => ({
      sessions: [first, second, third],
      activeSessionId,
    })

    it('activates the session at the same position when the active one in the middle is closed', () => {
      const next = sessionReducer(threeSessions(second.id), {
        type: 'CLOSE_SESSION',
        payload: { sessionId: second.id },
      })

      expect(next.sessions).toEqual([first, third])
      expect(next.activeSessionId).toBe(third.id)
    })

    it('activates the previous session when the active last one is closed', () => {
      const next = sessionReducer(threeSessions(third.id), { type: 'CLOSE_SESSION', payload: { sessionId: third.id } })

      expect(next.sessions).toEqual([first, second])
      expect(next.activeSessionId).toBe(second.id)
    })

    it('keeps the active session when an inactive one is closed', () => {
      const next = sessionReducer(threeSessions(first.id), { type: 'CLOSE_SESSION', payload: { sessionId: third.id } })

      expect(next.sessions).toEqual([first, second])
      expect(next.activeSessionId).toBe(first.id)
    })

    it('leaves no session and no active one when the last session is closed', () => {
      const onlySession: MultiSessionState = { sessions: [first], activeSessionId: first.id }

      const next = sessionReducer(onlySession, { type: 'CLOSE_SESSION', payload: { sessionId: first.id } })

      expect(next).toEqual({ sessions: [], activeSessionId: null })
    })

    it('keeps the state for an unknown id', () => {
      const next = sessionReducer(state, { type: 'CLOSE_SESSION', payload: { sessionId: 'unknown' } })

      expect(next).toBe(state)
    })
  })
})
