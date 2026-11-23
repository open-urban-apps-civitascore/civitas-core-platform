import { act, fireEvent, render, waitFor } from '@testing-library/react'
import { type Connection, ReactFlowProvider, type ReactFlowState, useStoreApi } from '@xyflow/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it } from 'vitest'

import messages from '@/messages/en.json'
import { cls } from '@/test-support/datastructureFixtures'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { createEmptyDiagram } from '../../services/diagramService'
import type { DatastructureDiagram, DatastructureNode } from '../../types/diagram'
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

const setup = (hasBottomBar = false) => {
  const view: { store?: ReturnType<typeof useStoreApi>; diagram?: DatastructureDiagram } = {}

  const Probe = () => {
    view.store = useStoreApi()
    view.diagram = useActiveDiagram().diagram
    return null
  }

  const Editor = () => {
    const sessionManager = useMultiSessionManager({ initialSession: session })
    return (
      <ActiveDiagramProviderComponent sessionManager={sessionManager}>
        <CanvasActionsProvider onImportFileClick={() => {}}>
          <DatastructureCanvas hasBottomBar={hasBottomBar} />
        </CanvasActionsProvider>
        <Probe />
      </ActiveDiagramProviderComponent>
    )
  }

  const { container } = render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReactFlowProvider initialWidth={800} initialHeight={600}>
        <ReadOnlyProvider isReadOnly={false}>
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

describe('DatastructureCanvas controls', () => {
  it.each([
    [true, true],
    [false, false],
  ])('move above the bottom bar on a narrow canvas only with a bottom bar (%s)', (hasBottomBar, isMoved) => {
    const { container } = setup(hasBottomBar)

    expect(container.querySelector('.react-flow__controls')?.classList.contains('@max-3xl:!mb-16')).toBe(isMoved)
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
