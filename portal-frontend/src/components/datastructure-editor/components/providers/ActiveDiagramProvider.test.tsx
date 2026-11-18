import { act, renderHook } from '@testing-library/react'
import type { ReactNode } from 'react'
import { describe, expect, it, vi } from 'vitest'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import type { UnloadedDiagramSession, UseMultiSessionReturn } from '../../types/session'
import { ActiveDiagramProviderComponent } from './ActiveDiagramProvider'

const unloadedSession: UnloadedDiagramSession = {
  id: 'version-1',
  name: 'Version 1.0.0',
  isLoaded: false,
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(0),
  created: new Date(0),
}

const createSessionManager = () =>
  ({
    sessions: [unloadedSession],
    activeSessionId: unloadedSession.id,
    activeSession: unloadedSession,
    getActiveSession: vi.fn(() => unloadedSession),
    getLoadedActiveSession: vi.fn(() => null),
    updateSessionDiagram: vi.fn(),
    markSessionDirty: vi.fn(),
    markFieldClean: vi.fn(),
  }) as unknown as UseMultiSessionReturn

const renderWithSessionManager = (sessionManager: UseMultiSessionReturn) =>
  renderHook(() => useActiveDiagram(), {
    wrapper: ({ children }: { children: ReactNode }) => (
      <ActiveDiagramProviderComponent sessionManager={sessionManager}>{children}</ActiveDiagramProviderComponent>
    ),
  })

describe('ActiveDiagramProviderComponent with an unloaded active session', () => {
  it('provides an empty diagram and no active session id', () => {
    const { result } = renderWithSessionManager(createSessionManager())

    expect(result.current.diagram.nodes).toEqual([])
    expect(result.current.diagram.edges).toEqual([])
    expect(result.current.activeSessionId).toBeNull()
  })

  it('keeps the same empty diagram across renders', () => {
    const { result, rerender } = renderWithSessionManager(createSessionManager())
    const firstDiagram = result.current.diagram

    rerender()

    expect(result.current.diagram).toBe(firstDiagram)
  })

  it('does not change the session when the diagram is edited', () => {
    const sessionManager = createSessionManager()
    const { result } = renderWithSessionManager(sessionManager)

    act(() => {
      result.current.addNode({ elementType: 'class', position: { x: 0, y: 0 } })
      result.current.clearSelection()
    })

    expect(sessionManager.updateSessionDiagram).not.toHaveBeenCalled()
    expect(sessionManager.markSessionDirty).not.toHaveBeenCalled()
    expect(sessionManager.markFieldClean).not.toHaveBeenCalled()
  })
})
