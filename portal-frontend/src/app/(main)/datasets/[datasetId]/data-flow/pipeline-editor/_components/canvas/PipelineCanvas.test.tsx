import { render, screen } from '@testing-library/react'
import { createRef, type ReactElement, type RefObject } from 'react'

import { ActivePipelineContext } from '../../_hooks/use-active-pipeline'
import { ReadOnlyProvider } from '../../_hooks/use-pipeline-read-only'
import type { ActivePipelineContextValue } from '../../_types/context'
import type { GeoPersistenceNodeData } from '../../_types/nodes'
import type { Pipeline, PipelineNode } from '../../_types/pipeline'
import { PipelineCanvas } from './PipelineCanvas'
import { ScreenToFlowPositionBridge } from './ScreenToFlowPositionBridge'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

// The canvas is a thin wrapper around the shared scaffold; mock it to capture the props it is given.
let lastScaffoldProps: Record<string, unknown> | null = null
vi.mock('@/components/node-editor/canvas/CanvasScaffold', () => ({
  CanvasScaffold: (props: Record<string, unknown>) => {
    lastScaffoldProps = props
    return <div data-testid="canvasScaffold" />
  },
}))

const nodeData: GeoPersistenceNodeData = {
  label: 'Geo Persistence',
  configured: true,
  entityType: 'persistence',
  tableId: 'table-1',
}

const sinkNode = (): PipelineNode =>
  ({
    id: 'geo-1',
    type: 'geoPersistence',
    position: { x: 0, y: 0 },
    selected: true,
    data: nodeData,
  }) as PipelineNode

const pipelineWith = (nodes: PipelineNode[]): Pipeline =>
  ({ id: 'pipeline-1', name: 'Test', nodes, edges: [] }) as unknown as Pipeline

const renderCanvas = (
  isReadOnly = false,
  pipeline: Pipeline | null = pipelineWith([sinkNode()]),
  canvasElementRef: RefObject<HTMLDivElement | null> = createRef(),
) => {
  const contextValue = {
    pipeline,
    canvasElementRef,
    dispatch: vi.fn(),
    addNode: vi.fn(),
    addEdge: vi.fn(),
    validateConnection: () => true,
    hideValidationPanel: vi.fn(),
  } as unknown as ActivePipelineContextValue

  render(
    <ReadOnlyProvider isReadOnly={isReadOnly}>
      <ActivePipelineContext.Provider value={contextValue}>
        <PipelineCanvas />
      </ActivePipelineContext.Provider>
    </ReadOnlyProvider>,
  )
}

describe('PipelineCanvas', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    lastScaffoldProps = null
  })

  it('renders the scaffold with the pipeline nodes', () => {
    renderCanvas()

    expect(screen.getByTestId('canvasScaffold')).toBeInTheDocument()
    expect(lastScaffoldProps?.nodes).toHaveLength(1)
    expect((lastScaffoldProps?.nodes as PipelineNode[])[0].id).toBe('geo-1')
  })

  it('renders the screen-to-canvas bridge inside the scaffold', () => {
    renderCanvas()
    expect((lastScaffoldProps?.children as ReactElement).type).toBe(ScreenToFlowPositionBridge)
  })

  it('puts the canvas element ref on the element around the scaffold', () => {
    const canvasElementRef = createRef<HTMLDivElement>()
    renderCanvas(false, pipelineWith([sinkNode()]), canvasElementRef)
    expect(canvasElementRef.current).toContainElement(screen.getByTestId('canvasScaffold'))
  })

  it('lets the user edit an editable pipeline', () => {
    renderCanvas(false)
    expect(lastScaffoldProps?.canEdit).toBe(true)
  })

  it('does not let the user edit a read-only pipeline', () => {
    renderCanvas(true)
    expect(lastScaffoldProps?.canEdit).toBe(false)
  })

  it('shows a hint instead of the scaffold when there is no active pipeline', () => {
    renderCanvas(false, null)

    expect(screen.queryByTestId('canvasScaffold')).not.toBeInTheDocument()
    expect(screen.getByText('canvas.noPipeline')).toBeInTheDocument()
  })
})
