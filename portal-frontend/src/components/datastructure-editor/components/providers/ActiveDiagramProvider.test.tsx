import { act, renderHook } from '@testing-library/react'
import type { Connection } from '@xyflow/react'
import type { ReactNode } from 'react'
import { describe, expect, it, vi } from 'vitest'

import { cls } from '@/test-support/datastructureFixtures'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { classifyStructuralEdge } from '../../services/containment'
import { createEmptyDiagram, diagramReducer } from '../../services/diagramService'
import type { DatastructureDiagram, DatastructureNode } from '../../types/diagram'
import type { Relationship, RelationshipType } from '../../types/elements'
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
    applyDiagramAction: vi.fn(),
    markSessionDirty: vi.fn(),
    markFieldClean: vi.fn(),
  }) as unknown as UseMultiSessionReturn

// The diagram after the first action the provider applied to the session.
const appliedDiagram = (sessionManager: UseMultiSessionReturn, diagram: DatastructureDiagram) => {
  const call = vi.mocked(sessionManager.applyDiagramAction).mock.calls[0]
  return call ? diagramReducer(diagram, call[1]) : undefined
}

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

    expect(sessionManager.applyDiagramAction).not.toHaveBeenCalled()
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

  const draw = (connection: Connection) => {
    const sessionManager = {
      ...createSessionManager(),
      sessions: [loadedSession],
      activeSession: loadedSession,
      getActiveSession: vi.fn(() => loadedSession),
      getLoadedActiveSession: vi.fn(() => loadedSession),
    } as unknown as UseMultiSessionReturn
    const { result } = renderWithSessionManager(sessionManager)

    const isValid = result.current.validateConnection(connection)
    act(() => result.current.addEdge(connection))

    const diagram = appliedDiagram(sessionManager, loadedSession.diagram)!
    return { isValid, edge: diagram.edges[0] }
  }

  const drawFromStationToSensor = () =>
    draw({ source: 'node-a', sourceHandle: 'right', target: 'node-b', targetHandle: 'left' })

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

  it('starts a composition of a class with itself as an optional part, and only that one', () => {
    const { isValid, edge } = draw({ source: 'node-a', sourceHandle: 'right', target: 'node-a', targetHandle: 'left' })

    expect(isValid).toBe(true)
    expect(edge.data!.relationship).toMatchObject({ source: 'node-a', target: 'node-a', sourceMultiplicity: '0..1' })
    expect(drawFromStationToSensor().edge.data!.relationship.sourceMultiplicity).toBeUndefined()
  })
})

describe('ActiveDiagramProviderComponent when the direction or type of a relationship changes', () => {
  // A station (node-a) contains sensors (node-b); the quality enumeration (node-q) is a part of the station.
  const relation = (id: string, source: string, target: string, type = 'composition') => ({
    id,
    type,
    source,
    target,
    sourceHandle: 'left',
    targetHandle: 'right',
    data: {
      relationship: {
        id,
        type,
        source,
        target,
        sourceMultiplicity: '0..*',
        sourceRole: 'sensors',
        targetMultiplicity: '1',
        targetRole: 'station',
      },
      label: '',
    },
  })

  const apply = (change: (current: ReturnType<typeof useActiveDiagram>) => void) => {
    const session: LoadedDiagramSession = {
      id: 'version-1',
      name: 'Version 1.0.0',
      isLoaded: true,
      isDirty: false,
      dirtyFields: new Set(),
      lastModified: new Date(0),
      created: new Date(0),
      diagram: {
        ...createEmptyDiagram(),
        nodes: [
          cls('a', 'Station', []),
          cls('b', 'Sensor', []),
          {
            ...cls('q', 'Quality', []),
            type: 'enumeration',
            data: { element: { id: 'q', name: 'Quality', type: 'enumeration', literals: [] } },
          },
        ] as unknown as DatastructureNode[],
        // The sensor inherits from the station (e3).
        edges: [
          relation('e1', 'node-b', 'node-a'),
          relation('e2', 'node-q', 'node-a'),
          relation('e3', 'node-b', 'node-a', 'inheritance'),
        ] as never,
      },
    }
    const sessionManager = {
      ...createSessionManager(),
      sessions: [session],
      activeSession: session,
      getActiveSession: vi.fn(() => session),
      getLoadedActiveSession: vi.fn(() => session),
    } as unknown as UseMultiSessionReturn
    const { result } = renderWithSessionManager(sessionManager)

    act(() => change(result.current))

    return appliedDiagram(sessionManager, session.diagram)
  }

  const reverse = (edgeId: string) => apply(current => current.reverseEdge(edgeId))
  const retype = (edgeId: string, type: RelationshipType) =>
    apply(current => current.changeRelationshipType(edgeId, type))
  const endsOf = (relationship: Relationship) => {
    const { sourceMultiplicity, sourceRole, targetMultiplicity, targetRole } = relationship
    return { sourceMultiplicity, sourceRole, targetMultiplicity, targetRole }
  }
  const noEnds = {
    sourceMultiplicity: undefined,
    sourceRole: undefined,
    targetMultiplicity: undefined,
    targetRole: undefined,
  }

  it('swaps source and target with their handles and drops cardinality and role', () => {
    const edge = reverse('e1')!.edges[0]

    expect(edge).toMatchObject({ source: 'node-a', target: 'node-b', sourceHandle: 'right', targetHandle: 'left' })
    expect(edge.data!.relationship).toMatchObject({ source: 'node-a', target: 'node-b' })
    expect(endsOf(edge.data!.relationship)).toEqual(noEnds)
  })

  it('keeps the reading direction when a composition becomes an inheritance', () => {
    // The station contains the sensor; as an inheritance, the station inherits from the sensor.
    const edge = retype('e1', 'inheritance')!.edges[0]

    expect(edge).toMatchObject({ type: 'inheritance', source: 'node-a', target: 'node-b' })
    expect(edge.data!.relationship).toMatchObject({ type: 'inheritance', source: 'node-a', target: 'node-b' })
    expect(endsOf(edge.data!.relationship)).toEqual(noEnds)
  })

  it('keeps the reading direction when an inheritance becomes a composition', () => {
    // The sensor inherits from the station; as a composition, the sensor contains the station.
    const edge = retype('e3', 'composition')!.edges.find(candidate => candidate.id === 'e3')!

    expect(edge).toMatchObject({ type: 'composition', source: 'node-a', target: 'node-b' })
    expect(classifyStructuralEdge(edge.data!.relationship)).toMatchObject({ containerId: 'node-b', partId: 'node-a' })
  })

  it('leaves an edge unchanged when the new type is not allowed in the reading direction', () => {
    // As an inheritance, the station would inherit from the quality enumeration.
    expect(retype('e2', 'inheritance')).toBeUndefined()
  })

  it('leaves an edge unchanged when the other direction is not allowed', () => {
    // Swapped, the enumeration would be the whole of the composition.
    expect(reverse('e2')).toBeUndefined()
  })
})

describe('ActiveDiagramProviderComponent after a relation is drawn', () => {
  const drawnSession = (id: string): LoadedDiagramSession => ({
    id,
    name: id,
    isLoaded: true,
    isDirty: false,
    dirtyFields: new Set(),
    lastModified: new Date(0),
    created: new Date(0),
    diagram: {
      ...createEmptyDiagram(),
      nodes: [{ ...cls('a', 'Station', []), selected: true }, cls('b', 'Sensor', [])] as unknown as DatastructureNode[],
    },
  })

  const renderWithSessions = () => {
    let manager: UseMultiSessionReturn | undefined
    const Wrapper = ({ children }: { children: ReactNode }) => {
      manager = useMultiSessionManager({ initialSession: drawnSession('version-1') })
      return <ActiveDiagramProviderComponent sessionManager={manager}>{children}</ActiveDiagramProviderComponent>
    }
    const view = renderHook(() => useActiveDiagram(), { wrapper: Wrapper })
    return { ...view, manager: () => manager! }
  }

  const draw = (result: { current: ReturnType<typeof useActiveDiagram> }) => {
    let newEdgeId: string | undefined
    act(() => {
      newEdgeId = result.current.addEdge({
        source: 'node-a',
        sourceHandle: 'right',
        target: 'node-b',
        targetHandle: 'left',
      })
    })
    return newEdgeId!
  }

  it('returns the id of the new composition and marks it as new', () => {
    const { result } = renderWithSessions()

    const newEdgeId = draw(result)

    expect(result.current.diagram.edges[0]).toMatchObject({ id: newEdgeId, type: 'composition' })
    expect(result.current.newEdgeId).toBe(newEdgeId)
  })

  it('keeps both changes when React Flow selects an edge and deselects a node in one tick', () => {
    const { result } = renderWithSessions()
    const newEdgeId = draw(result)

    act(() => {
      result.current.dispatch({ type: 'EDGE_CHANGES', payload: [{ type: 'select', id: newEdgeId, selected: true }] })
      result.current.dispatch({ type: 'NODE_CHANGES', payload: [{ type: 'select', id: 'node-a', selected: false }] })
    })

    expect(result.current.selectedEdge?.id).toBe(newEdgeId)
    expect(result.current.selectedNode).toBeUndefined()
  })

  it('selects only the new edge', () => {
    const { result } = renderWithSessions()
    const newEdgeId = draw(result)

    act(() => result.current.selectOnlyEdge(newEdgeId))

    expect(result.current.selectedEdge?.id).toBe(newEdgeId)
    expect(result.current.selectedNode).toBeUndefined()
  })

  it('forgets the new edge once a node is selected after it', () => {
    const { result } = renderWithSessions()
    const newEdgeId = draw(result)
    act(() => result.current.selectOnlyEdge(newEdgeId))

    act(() => result.current.selectNode('node-b'))

    expect(result.current.newEdgeId).toBeNull()
  })

  it('keeps the new edge while the selection is cleared before it is selected', () => {
    const { result } = renderWithSessions()
    const newEdgeId = draw(result)

    act(() => result.current.clearSelection())

    expect(result.current.newEdgeId).toBe(newEdgeId)
  })

  it('forgets the new edge when another version is shown', () => {
    const { result, manager } = renderWithSessions()
    draw(result)

    act(() => {
      manager().createSession({ id: 'version-2', name: 'version-2' })
    })
    act(() => manager().switchToSession('version-2'))

    expect(result.current.newEdgeId).toBeNull()
  })
})
