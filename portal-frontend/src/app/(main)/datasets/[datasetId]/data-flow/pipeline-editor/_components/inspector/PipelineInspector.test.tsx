import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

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

const { mockPermissions, mockStorageOfNode } = vi.hoisted(() => ({
  mockPermissions: { canEditDataStorages: true, canReadDatastructures: true },
  mockStorageOfNode: { current: undefined as unknown },
}))
vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => mockPermissions,
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  PIPELINES_QUERY_KEY: 'pipelines',
  useGetPipelines: () => ({ data: { data: [] } }),
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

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
  useDatasetStorages: () => ({ activeDataSinkOfType: () => storage, dataSinkOfNode: () => mockStorageOfNode.current }),
}))
vi.mock('../../_hooks/use-datastructure-version-info', () => ({
  parseCompositeKey: () => null,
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
  beforeEach(() => {
    mockPermissions.canEditDataStorages = true
    mockStorageOfNode.current = undefined
  })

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

describe('PipelineInspector Data storage of a sink node', () => {
  beforeEach(() => {
    mockPermissions.canEditDataStorages = true
    mockStorageOfNode.current = { ...storage, description: 'Holds geodata' }
  })

  it('shows the description of the storage and opens its edit modal from the header menu', async () => {
    renderInspector()
    expect(screen.getByText('Holds geodata')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'menuLabel' }))
    await userEvent.click(screen.getByRole('menuitem', { name: 'edit' }))

    expect(screen.getByRole('heading', { name: 'modal.editTitle' })).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: /^modal\.name/ })).toHaveValue('Geo')
  })

  it('gives the focus back to the header menu when the edit modal closes', async () => {
    renderInspector()
    await userEvent.click(screen.getByRole('button', { name: 'menuLabel' }))
    await userEvent.click(screen.getByRole('menuitem', { name: 'edit' }))
    await userEvent.click(screen.getByRole('button', { name: 'cancel' }))

    expect(screen.getByRole('button', { name: 'menuLabel' })).toHaveFocus()
  })

  it.each([
    ['in a read-only pipeline', () => renderInspector({}, true)],
    [
      'without the right to edit storages',
      () => {
        mockPermissions.canEditDataStorages = false
        renderInspector()
      },
    ],
    [
      'for a storage scheduled for deletion',
      () => {
        mockStorageOfNode.current = { ...storage, status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }
        renderInspector()
      },
    ],
  ])('offers no edit %s', (_case, renderCase) => {
    renderCase()
    expect(screen.queryByRole('button', { name: 'menuLabel' })).not.toBeInTheDocument()
  })
})

describe('PipelineInspector edge properties', () => {
  beforeEach(() => {
    mockStorageOfNode.current = undefined
  })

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
