'use client'

import { useCallback, useReducer } from 'react'

import {
  createInitialSessionState,
  getActiveSession as getActiveSessionFromState,
  getAllSessions as getAllSessionsFromState,
  getLoadedActiveSession as getLoadedActiveSessionFromState,
  sessionReducer,
} from '../services/sessionService'
import type { DatastructureDiagram } from '../types/diagram'
import type {
  AddSessionOptions,
  DiagramSession,
  DirtyField,
  LoadedDiagramSession,
  UseMultiSessionReturn,
} from '../types/session'

interface MultiSessionManagerInput {
  initialSession?: DiagramSession
  sessionManager?: UseMultiSessionReturn
  shouldStartWithoutSession?: boolean
}

export const useMultiSessionManager = ({
  initialSession,
  sessionManager: externalSessionManager,
  shouldStartWithoutSession = false,
}: MultiSessionManagerInput): UseMultiSessionReturn => {
  const [state, dispatch] = useReducer(sessionReducer, undefined, () =>
    createInitialSessionState(initialSession, shouldStartWithoutSession),
  )

  const createSession = useCallback(
    (name?: string): string => {
      const newSessionId = crypto.randomUUID()
      dispatch({
        type: 'CREATE_SESSION',
        payload: { name },
      })
      return newSessionId
    },
    [dispatch],
  )

  const closeSession = useCallback(
    (sessionId: string, sessionName?: string): void => {
      dispatch({
        type: 'CLOSE_SESSION',
        payload: { sessionId, sessionName },
      })
    },
    [dispatch],
  )

  const setSession = useCallback(
    (sessionId: string, session: DiagramSession): void => {
      dispatch({
        type: 'SET_SESSION',
        payload: { sessionId, session },
      })
    },
    [dispatch],
  )

  const switchToSession = useCallback(
    (sessionId: string): void => {
      dispatch({
        type: 'SWITCH_SESSION',
        payload: { sessionId },
      })
    },
    [dispatch],
  )

  const updateSessionName = useCallback(
    (sessionId: string, name: string): void => {
      dispatch({
        type: 'UPDATE_SESSION_NAME',
        payload: { sessionId, name },
      })
    },
    [dispatch],
  )

  const updateSessionDiagram = useCallback(
    (sessionId: string, diagram: DatastructureDiagram): void => {
      dispatch({
        type: 'UPDATE_SESSION_DIAGRAM',
        payload: { sessionId, diagram },
      })
    },
    [dispatch],
  )

  const markSessionDirty = useCallback(
    (sessionId: string, dirtyField: DirtyField): void => {
      dispatch({
        type: 'MARK_SESSION_DIRTY',
        payload: { sessionId, dirtyField },
      })
    },
    [dispatch],
  )

  const markSessionClean = useCallback(
    (sessionId: string): void => {
      dispatch({
        type: 'MARK_SESSION_CLEAN',
        payload: { sessionId },
      })
    },
    [dispatch],
  )

  const markFieldClean = useCallback(
    (sessionId: string, dirtyField: DirtyField): void => {
      dispatch({
        type: 'MARK_FIELD_CLEAN',
        payload: { sessionId, dirtyField },
      })
    },
    [dispatch],
  )

  const addSession = useCallback(
    (session: DiagramSession, options?: AddSessionOptions): void => {
      dispatch({
        type: 'ADD_SESSION',
        payload: { session, ...options },
      })
    },
    [dispatch],
  )

  const loadSession = useCallback(
    (session: LoadedDiagramSession): void => {
      dispatch({
        type: 'LOAD_SESSION',
        payload: { session },
      })
    },
    [dispatch],
  )

  const replaceSession = useCallback(
    (sessionId: string, session: DiagramSession): void => {
      dispatch({
        type: 'REPLACE_SESSION',
        payload: { sessionId, session },
      })
    },
    [dispatch],
  )

  const removeSession = useCallback(
    (sessionId: string): void => {
      dispatch({
        type: 'REMOVE_SESSION',
        payload: { sessionId },
      })
    },
    [dispatch],
  )

  const getActiveSession = useCallback((): DiagramSession | null => {
    return getActiveSessionFromState(state)
  }, [state])

  const getLoadedActiveSession = useCallback((): LoadedDiagramSession | null => {
    return getLoadedActiveSessionFromState(state)
  }, [state])

  const getAllSessions = useCallback((): DiagramSession[] => {
    return getAllSessionsFromState(state)
  }, [state])

  const activeSession = getActiveSession()

  return (
    externalSessionManager || {
      sessions: state.sessions,
      activeSessionId: state.activeSessionId,
      activeSession,
      createSession,
      closeSession,
      setSession,
      switchToSession,
      updateSessionName,
      updateSessionDiagram,
      markSessionDirty,
      markSessionClean,
      markFieldClean,
      addSession,
      loadSession,
      replaceSession,
      removeSession,
      getActiveSession,
      getLoadedActiveSession,
      getAllSessions,
    }
  )
}
