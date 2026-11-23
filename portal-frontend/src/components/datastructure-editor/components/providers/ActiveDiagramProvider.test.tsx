import { act, renderHook } from '@testing-library/react'
import type { ReactNode } from 'react'
import { describe, expect, it, vi } from 'vitest'

import { cls } from '@/test-support/datastructureFixtures'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { classifyStructuralEdge } from '../../services/containment'
import { createEmptyDiagram } from '../../services/diagramService'
import type { DatastructureDiagram, DatastructureNode } from '../../types/diagram'
import type { LoadedDiagramSession, UnloadedDiagramSession, UseMultiSessionReturn } from '../../types/session'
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

describe('ActiveDiagramProviderComponent when a relationship is drawn', () => {
  const loadedSession: LoadedDiagramSession = {
    id: 'version-1',
    name: 'Version 1.0.0',
    isLoaded: true,
    isDirty: false,
    dirtyFields: new Set(),
    lastModified: new Date(0),
    created: new Date(0),
    diagram: {
      ...createEmptyDiagram(),
      nodes: [cls('a', 'Station', []), cls('b', 'Sensor', [])] as unknown as DatastructureNode[],
    },
  }

  const drawFromStationToSensor = () => {
    const sessionManager = {
      ...createSessionManager(),
      sessions: [loadedSession],
      activeSession: loadedSession,
      getActiveSession: vi.fn(() => loadedSession),
      getLoadedActiveSession: vi.fn(() => loadedSession),
    } as unknown as UseMultiSessionReturn
    const { result } = renderWithSessionManager(sessionManager)
    const connection = { source: 'node-a', sourceHandle: 'right', target: 'node-b', targetHandle: 'left' }

    const isValid = result.current.validateConnection(connection)
    act(() => result.current.addEdge(connection))

    const diagram = vi.mocked(sessionManager.updateSessionDiagram).mock.calls[0][1] as DatastructureDiagram
    return { isValid, edge: diagram.edges[0] }
  }

  it('makes the class where the drag starts the whole of the composition', () => {
    const { isValid, edge } = drawFromStationToSensor()

    expect(isValid).toBe(true)
    expect(edge).toMatchObject({ type: 'composition', source: 'node-b', target: 'node-a' })
    expect(classifyStructuralEdge(edge.data!.relationship)).toMatchObject({ containerId: 'node-a', partId: 'node-b' })
  })

  it('keeps the handles the relationship was drawn between', () => {
    const { edge } = drawFromStationToSensor()

    expect(edge).toMatchObject({ sourceHandle: 'left', targetHandle: 'right' })
  })
})
