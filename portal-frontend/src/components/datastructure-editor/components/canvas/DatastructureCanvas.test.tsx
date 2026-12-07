import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { type Connection, ReactFlowProvider, type ReactFlowState, useStoreApi } from '@xyflow/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it } from 'vitest'

import messages from '@/messages/en.json'
import { cls } from '@/test-support/datastructureFixtures'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { NodeExpansionProvider } from '../../hooks/use-node-expansion'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { createEmptyDiagram } from '../../services/diagramService'
import type { DatastructureDiagram, DatastructureEdge, DatastructureNode } from '../../types/diagram'
import type { LoadedDiagramSession } from '../../types/session'
import { ActiveDiagramProviderComponent } from '../providers/ActiveDiagramProvider'
import { DatastructureCanvas } from './DatastructureCanvas'

// A station (node-a), already selected, and a sensor (node-b).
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
    nodes: [{ ...cls('a', 'Station', []), selected: true }, cls('b', 'Sensor', [])] as unknown as DatastructureNode[],
  },
}

// Drawn from the right handle of the station to the left handle of the sensor.
const drawn: Connection = { source: 'node-a', sourceHandle: 'right', target: 'node-b', targetHandle: 'left' }

const connectionInProgress = {
  inProgress: true,
  isValid: null,
  from: { x: 0, y: 0 },
  fromHandle: { id: 'right', nodeId: 'node-a', type: 'source', position: 'right', x: 0, y: 0, width: 7, height: 7 },
  fromPosition: 'right',
  fromNode: { id: 'node-a' },
  to: { x: 100, y: 0 },
  toHandle: null,
  toPosition: 'left',
  toNode: null,
  pointer: { x: 100, y: 0 },
} as unknown as ReactFlowState['connection']

const setup = (hasBottomBar = false, initialSession = session, hasEmptyState = false, isReadOnly = false) => {
  const view: { store?: ReturnType<typeof useStoreApi>; diagram?: DatastructureDiagram } = {}

  const Probe = () => {
    view.store = useStoreApi()
    view.diagram = useActiveDiagram().diagram
    return null
  }

  const Editor = () => {
    const sessionManager = useMultiSessionManager({ initialSession })
    return (
      <ActiveDiagramProviderComponent sessionManager={sessionManager}>
        <CanvasActionsProvider
          onImportFileClick={() => {}}
          getSessionDiagram={() => null}
          mergeStructureIntoSession={() => false}
        >
          <DatastructureCanvas hasBottomBar={hasBottomBar} hasEmptyState={hasEmptyState} />
        </CanvasActionsProvider>
        <Probe />
      </ActiveDiagramProviderComponent>
    )
  }

  const { container } = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReactFlowProvider initialWidth={800} initialHeight={600}>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <Editor />
        </ReadOnlyProvider>
      </ReactFlowProvider>
    </NextIntlClientProvider>,
  )

  const state = () => view.store!.getState()
  const startConnection = () =>
    act(() => {
      state().onConnectStart?.(new MouseEvent('mousedown'), {
        nodeId: 'node-a',
        handleId: 'right',
        handleType: 'source',
      })
      view.store!.setState({ connection: connectionInProgress })
    })
  const release = () => act(() => state().onConnect?.(drawn))

  return { container, view, state, startConnection, release }
}

describe('DatastructureCanvas when elements are added from the bottom bar', () => {
  it('puts each new class at its own place', () => {
    const { view } = setup(true)

    for (let count = 0; count < 3; count++) fireEvent.click(screen.getByRole('button', { name: 'Class' }))

    const positions = view.diagram!.nodes.slice(2).map(node => `${node.position.x},${node.position.y}`)
    expect(positions).toHaveLength(3)
    expect(new Set(positions).size).toBe(3)
  })
})

describe('DatastructureCanvas controls', () => {
  it.each([
    [true, true],
    [false, false],
  ])('move above the bottom bar on a narrow canvas only with a bottom bar (%s)', (hasBottomBar, isMoved) => {
    const { container } = setup(hasBottomBar)

    expect(container.querySelector('.react-flow__controls')?.classList.contains('@max-3xl:!mb-16')).toBe(isMoved)
  })
})

describe('DatastructureCanvas with an empty version', () => {
  const emptySession: LoadedDiagramSession = { ...session, diagram: createEmptyDiagram() }

  it('fits the view once the first element ends the empty state', async () => {
    const { state } = setup(false, emptySession, true)
    expect(state().fitViewOptions).not.toMatchObject({ maxZoom: 1 })

    fireEvent.click(screen.getByRole('button', { name: 'New Class' }))

    await waitFor(() => expect(state().fitViewOptions).toMatchObject({ maxZoom: 1 }))
  })
})

describe('DatastructureCanvas in read-only mode', () => {
  it('takes the measured size of a node but not a move', () => {
    const { view, state } = setup(false, session, false, true)

    act(() =>
      state().onNodesChange?.([
        { type: 'dimensions', id: 'node-b', dimensions: { width: 120, height: 80 }, setAttributes: true },
        { type: 'position', id: 'node-b', position: { x: 500, y: 500 } },
      ]),
    )

    const sensor = view.diagram!.nodes.find(node => node.id === 'node-b')
    expect(sensor?.measured).toEqual({ width: 120, height: 80 })
    expect(sensor?.position).toEqual({ x: 0, y: 0 })
  })
})

describe('DatastructureCanvas when a relation is drawn', () => {
  it('shows the preview as a dashed blue line', () => {
    const { container, startConnection } = setup()

    startConnection()

    const path = container.querySelector('.react-flow__connection-path') as SVGPathElement
    expect(path).toHaveStyle({ stroke: '#0066cc', strokeWidth: '2', strokeDasharray: '6 4' })
  })

  it('cancels the drag on Escape and creates no edge when released afterwards', () => {
    const { view, state, startConnection, release } = setup()
    // React Flow ends a drag on mouseup.
    let endedDrags = 0
    const countEndedDrag = () => endedDrags++
    document.addEventListener('mouseup', countEndedDrag)

    startConnection()
    fireEvent.keyDown(document, { key: 'Escape' })

    expect(state().connection.inProgress).toBe(false)
    expect(endedDrags).toBe(1)
    release()
    expect(view.diagram!.edges).toEqual([])
    document.removeEventListener('mouseup', countEndedDrag)
  })

  it('creates no edge when a drag ends without a target and the pane is clicked (behaviour of React Flow)', () => {
    const { container, view, startConnection } = setup()

    startConnection()
    // Without a target handle React Flow ends the drag without calling onConnect.
    act(() =>
      view.store!.setState({
        connection: { ...connectionInProgress, inProgress: false } as unknown as ReactFlowState['connection'],
      }),
    )
    fireEvent.click(container.querySelector('.react-flow__pane') as HTMLElement)

    expect(view.diagram!.edges).toEqual([])
  })

  it('selects only the new composition after the click that follows the release', async () => {
    const { container, view, startConnection, release } = setup()

    startConnection()
    release()
    // The browser clicks the pane after mouseup, which clears the selection.
    fireEvent.click(container.querySelector('.react-flow__pane') as HTMLElement)

    await waitFor(() => expect(view.diagram!.edges[0]).toMatchObject({ type: 'composition', selected: true }))
    expect(view.diagram!.nodes.map(node => node.selected)).toEqual([false, false])
  })

  it('draws again after a canceled drag', () => {
    const { view, startConnection, release } = setup()

    startConnection()
    fireEvent.keyDown(document, { key: 'Escape' })
    startConnection()
    release()

    expect(view.diagram!.edges).toHaveLength(1)
  })
})

describe('DatastructureCanvas with collapsed branches', () => {
  // The sensor is a part of the station, the reading a part of the sensor.
  const composition = (part: string, whole: string) =>
    ({
      id: `edge-${part}`,
      type: 'composition',
      source: part,
      target: whole,
      data: { relationship: { id: `rel-${part}`, type: 'composition', source: part, target: whole } },
    }) as unknown as DatastructureEdge

  const branchSession: LoadedDiagramSession = {
    ...session,
    diagram: {
      ...createEmptyDiagram(),
      nodes: [
        cls('a', 'Station', []),
        { ...cls('b', 'Sensor', []), selected: true },
        cls('c', 'Reading', []),
      ] as unknown as DatastructureNode[],
      edges: [composition('node-b', 'node-a'), { ...composition('node-c', 'node-b'), selected: true }],
    },
  }

  const renderWithBranches = (initialSession: LoadedDiagramSession = branchSession) => {
    const view: { store?: ReturnType<typeof useStoreApi>; diagram?: DatastructureDiagram } = {}
    const Probe = () => {
      view.store = useStoreApi()
      view.diagram = useActiveDiagram().diagram
      return null
    }
    const Editor = () => {
      const sessionManager = useMultiSessionManager({ initialSession })
      return (
        <ActiveDiagramProviderComponent sessionManager={sessionManager}>
          <CanvasActionsProvider
            onImportFileClick={() => {}}
            getSessionDiagram={() => null}
            mergeStructureIntoSession={() => false}
          >
            <DatastructureCanvas hasBottomBar={false} />
          </CanvasActionsProvider>
          <Probe />
        </ActiveDiagramProviderComponent>
      )
    }
    const { container } = render(
      <NextIntlClientProvider locale="en" messages={messages}>
        <ReactFlowProvider initialWidth={800} initialHeight={600}>
          <ReadOnlyProvider isReadOnly={false}>
            <NodeExpansionProvider>
              <Editor />
            </NodeExpansionProvider>
          </ReadOnlyProvider>
        </ReactFlowProvider>
      </NextIntlClientProvider>,
    )
    const shownNames = () => [...container.querySelectorAll('.react-flow__node')].map(node => node.textContent)
    return { container, view, shownNames }
  }

  // React Flow keeps nodes invisible until they are measured, which jsdom never does.
  const branchButton = (name: string) => screen.getByLabelText(name, { selector: 'button' })

  it('has a branch button only at a container', () => {
    renderWithBranches()

    expect(branchButton('Collapse the branch of Station')).toBeInTheDocument()
    expect(branchButton('Collapse the branch of Sensor')).toBeInTheDocument()
    expect(screen.queryByLabelText('Collapse the branch of Reading', { selector: 'button' })).not.toBeInTheDocument()
  })

  it('hides the parts on every level below the container and shows their number on its button', () => {
    const { view, shownNames } = renderWithBranches()
    expect(shownNames()).toHaveLength(3)

    fireEvent.click(branchButton('Collapse the branch of Station'))

    expect(shownNames()).toHaveLength(1)
    expect(shownNames()[0]).toContain('Station')
    expect(branchButton('Expand the branch of Station (2 elements)')).toHaveTextContent('+2')
    expect(view.store!.getState().edges.map(edge => edge.hidden)).toEqual([true, true])
  })

  it('hides only the branch of the container whose button is clicked', () => {
    const { shownNames } = renderWithBranches()

    fireEvent.click(branchButton('Collapse the branch of Sensor'))

    expect(shownNames()).toHaveLength(2)
    expect(branchButton('Expand the branch of Sensor (1 element)')).toHaveTextContent('+1')
  })

  it('unselects the hidden node and edge and keeps them from being deleted', async () => {
    const { view } = renderWithBranches()

    fireEvent.click(branchButton('Collapse the branch of Station'))

    await waitFor(() => expect(view.diagram!.nodes.map(node => !!node.selected)).toEqual([false, false, false]))
    expect(view.diagram!.edges.map(edge => !!edge.selected)).toEqual([false, false])
    expect(view.diagram).toMatchObject({ isDirty: false })
    const { nodes, edges } = view.store!.getState()
    expect(nodes.filter(node => node.hidden).map(node => node.deletable)).toEqual([false, false])
    expect(edges.map(edge => edge.deletable)).toEqual([false, false])
  })

  it('counts a part that another collapsed container hides and shows it again on a click', () => {
    // The station and the depot both contain the sensor.
    const sharedSession: LoadedDiagramSession = {
      ...session,
      diagram: {
        ...createEmptyDiagram(),
        nodes: [
          cls('a', 'Station', []),
          cls('b', 'Sensor', []),
          cls('d', 'Depot', []),
        ] as unknown as DatastructureNode[],
        edges: [composition('node-b', 'node-a'), { ...composition('node-b', 'node-d'), id: 'edge-b-d' }],
      },
    }
    const { shownNames } = renderWithBranches(sharedSession)

    fireEvent.click(branchButton('Collapse the branch of Station'))

    expect(shownNames()).toHaveLength(2)
    expect(branchButton('Expand the branch of Depot (1 element)')).toHaveTextContent('+1')

    fireEvent.click(branchButton('Expand the branch of Depot (1 element)'))

    expect(shownNames()).toHaveLength(3)
    expect(branchButton('Collapse the branch of Station')).toBeInTheDocument()
    expect(branchButton('Collapse the branch of Depot')).toBeInTheDocument()
  })

  it('shows the branch again and leaves the diagram unchanged', () => {
    const { view, shownNames } = renderWithBranches()

    fireEvent.click(branchButton('Collapse the branch of Station'))
    fireEvent.click(branchButton('Expand the branch of Station (2 elements)'))

    expect(shownNames()).toHaveLength(3)
    expect(view.diagram).toMatchObject({ isDirty: false })
    expect(view.diagram!.nodes.some(node => node.hidden || 'hiddenBranchCount' in node.data)).toBe(false)
  })
})
