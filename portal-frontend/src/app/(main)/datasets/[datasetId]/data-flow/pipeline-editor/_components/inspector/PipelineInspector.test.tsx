import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'

import { ActivePipelineContext } from '../../_hooks/use-active-pipeline'
import { ReadOnlyProvider } from '../../_hooks/use-pipeline-read-only'
import type { ActivePipelineContextValue } from '../../_types/context'
import type { GeoPersistenceNodeData } from '../../_types/nodes'
import type { PipelineNode } from '../../_types/pipeline'
import { PipelineInspector } from './PipelineInspector'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const storage: DataSink = {
  id: 'sink-postgis',
  dataSetId: 'dataset-1',
  name: 'Geo',
  pipelineIds: [],
  dataSinkType: DATASINK_TYPES.POSTGIS,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: {
    tables: [
      {
        id: 'table-1',
        dataSetId: 'dataset-1',
        dataSinkId: 'sink-postgis',
        name: 'roads',
        element: 'urn:test:element:roads',
        status: DATASINK_STATUS.PROVISIONED,
        inUseByLayer: false,
        createdAt: '2026-01-01T00:00:00',
        modifiedAt: '2026-01-01T00:00:00',
      },
    ],
    entityTypes: [],
  },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
}

// The GeoPersistencePanel reads the Dataset's storages and the chosen table's data structure; stub both
// so the inspector can route to the real panel without the API layer.
vi.mock('../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => ({ activeDataSinkOfType: () => storage, dataSinkOfNode: () => undefined }),
}))
vi.mock('../../_hooks/use-datastructure-version-info', () => ({
  useDatastructureVersionInfo: () => ({ name: undefined, versionNumber: undefined, status: undefined }),
}))

const nodeData: GeoPersistenceNodeData = {
  label: 'Geo Persistence',
  configured: true,
  entityType: 'persistence',
  tableId: 'table-1',
}

const selectedNode = { id: 'geo-1', type: 'geoPersistence', position: { x: 0, y: 0 }, data: nodeData } as PipelineNode

const renderInspector = (overrides: Partial<ActivePipelineContextValue> = {}, isReadOnly = false) => {
  const contextValue = {
    pipeline: { nodes: [selectedNode], edges: [] },
    selectedNode,
    selectedEdge: null,
    updateNode: vi.fn(),
    shouldShowValidationPanel: false,
    validationResult: null,
    ...overrides,
  } as unknown as ActivePipelineContextValue

  render(
    <QueryClientProvider client={new QueryClient()}>
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <ActivePipelineContext.Provider value={contextValue}>
          <PipelineInspector />
        </ActivePipelineContext.Provider>
      </ReadOnlyProvider>
    </QueryClientProvider>,
  )
}

describe('PipelineInspector', () => {
  it('routes a selected sink node to its domain panel', () => {
    renderInspector()
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toBeInTheDocument()
  })

  it('leaves the panel editable in an editable pipeline', () => {
    renderInspector()
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toBeEnabled()
  })

  it('locks the panel of an editable node in a read-only pipeline', () => {
    renderInspector({}, true)
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toBeDisabled()
  })

  it('shows the empty hint when nothing is selected', () => {
    renderInspector({ selectedNode: null })
    expect(screen.getByText('inspector.noNodeSelected')).toBeInTheDocument()
  })

  it('shows the validation panel when a validation result is to be shown', () => {
    renderInspector({
      shouldShowValidationPanel: true,
      validationResult: { isValid: true, errors: [], warnings: [] },
    } as unknown as Partial<ActivePipelineContextValue>)
    expect(screen.getAllByText('validation.results').length).toBeGreaterThan(0)
  })
})

describe('PipelineInspector edge properties', () => {
  const sourceNode = {
    ...selectedNode,
    id: 'geo-1',
    data: { ...nodeData, label: 'Geospatial Data Storage' },
  } as PipelineNode
  const mappingNode = {
    ...selectedNode,
    id: 'mapping-1',
    type: 'mapping',
    data: { label: 'Roads mapping' },
  } as PipelineNode

  it('shows the names of source and target instead of their ids', () => {
    const contextValue = {
      pipeline: { nodes: [sourceNode, mappingNode] },
      selectedNode: null,
      selectedEdge: { id: 'edge-1', source: 'geo-1', target: 'mapping-1' },
      shouldShowValidationPanel: false,
      validationResult: null,
    } as unknown as ActivePipelineContextValue

    render(
      <ReadOnlyProvider isReadOnly={false}>
        <ActivePipelineContext.Provider value={contextValue}>
          <PipelineInspector />
        </ActivePipelineContext.Provider>
      </ReadOnlyProvider>,
    )

    expect(screen.getByText('nodeTypes.geoPersistence')).toBeInTheDocument()
    expect(screen.getByText('Roads mapping')).toBeInTheDocument()
    expect(screen.queryByText('geo-1')).not.toBeInTheDocument()
    expect(screen.queryByText('mapping-1')).not.toBeInTheDocument()
  })
})
