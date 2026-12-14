import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES, DataSinkStatus } from '@/types/datasinks'

import type { GeoPersistenceNodeData } from '../../../_types/nodes'
import { GeoPersistencePanel } from './GeoPersistencePanel'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const DATASTRUCTURE_ID = '6f1c2b8e-3a4d-4e5f-9a0b-1c2d3e4f5a6b'
const VERSION_ID = '0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d'

const table = (id: string, name: string, status: DataSinkStatus = DATASINK_STATUS.PROVISIONED) => ({
  id,
  dataSetId: 'dataset-1',
  dataSinkId: 'sink-postgis',
  name,
  element: `urn:test:element:${name}`,
  dataStructureVersion: {
    id: VERSION_ID,
    version: '1.0.0',
    description: null,
    dataStructureVersionStatus: 'AVAILABLE' as const,
    dataStructureId: DATASTRUCTURE_ID,
    createdAt: '2026-01-01T00:00:00',
    modifiedAt: '2026-01-01T00:00:00',
  },
  status,
  inUseByLayer: false,
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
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
      table('table-1', 'roads'),
      table('table-2', 'rivers'),
      table('table-gone', 'archived', DATASINK_STATUS.SCHEDULED_FOR_DELETION),
    ],
    entityTypes: [],
  },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
}

const mockActiveDataSinkOfType = vi.fn().mockReturnValue(storage)
vi.mock('../../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => ({ activeDataSinkOfType: (...args: unknown[]) => mockActiveDataSinkOfType(...args) }),
}))

const mockVersionInfo = vi.fn().mockReturnValue({ name: 'Test Structure', versionNumber: '1.0.0', status: 'AVAILABLE' })
vi.mock('../../../_hooks/use-datastructure-version-info', () => ({
  useDatastructureVersionInfo: (...args: unknown[]) => mockVersionInfo(...args),
}))

const nodeData: GeoPersistenceNodeData = {
  label: 'Geo Persistence',
  configured: false,
  entityType: 'persistence',
  tableId: '',
}

const renderPanel = (
  overrides: Partial<GeoPersistenceNodeData> = {},
  onUpdate: (data: Partial<GeoPersistenceNodeData>) => void = vi.fn(),
  isLocked = false,
) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <GeoPersistencePanel data={{ ...nodeData, ...overrides }} onUpdate={onUpdate} isLocked={isLocked} />
    </QueryClientProvider>,
  )

describe('GeoPersistencePanel', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockActiveDataSinkOfType.mockReturnValue(storage)
    mockVersionInfo.mockReturnValue({ name: 'Test Structure', versionNumber: '1.0.0', status: 'AVAILABLE' })
  })

  it('reads the Geospatial storage of the Dataset', () => {
    renderPanel()
    expect(mockActiveDataSinkOfType).toHaveBeenCalledWith(DATASINK_TYPES.POSTGIS)
  })

  it('marks the table select as invalid while no table is chosen', () => {
    renderPanel({ tableId: '' })
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toHaveAttribute('aria-invalid', 'true')
  })

  it('shows no details while no table is chosen', () => {
    renderPanel({ tableId: '' })
    expect(screen.queryByText('geoPersistencePanel.details')).not.toBeInTheDocument()
  })

  it('marks the table select as valid once a table is chosen', () => {
    renderPanel({ tableId: 'table-1' })
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toHaveAttribute('aria-invalid', 'false')
  })

  it('shows the data structure of the chosen table in read-only details', () => {
    renderPanel({ tableId: 'table-1' })

    expect(mockVersionInfo).toHaveBeenCalledWith(`${DATASTRUCTURE_ID}/${VERSION_ID}`)
    expect(screen.getByText('geoPersistencePanel.details')).toBeInTheDocument()
    expect(screen.getByText('Test Structure')).toBeInTheDocument()
    expect(screen.getByTestId('statusBadge')).toHaveTextContent('status.AVAILABLE')
  })

  it('links to the data structure version of the chosen table in a new tab', () => {
    renderPanel({ tableId: 'table-1' })

    const link = screen.getByRole('link', { name: 'open' })
    expect(link).toHaveAttribute(
      'href',
      `/datastructures/${DATASTRUCTURE_ID}?tab=structureDefinition&version=${VERSION_ID}`,
    )
    expect(link).toHaveAttribute('target', '_blank')
    expect(link).toHaveAttribute('rel', 'noopener noreferrer')
  })

  it('disables the table select in a locked panel', () => {
    renderPanel({ tableId: 'table-1' }, vi.fn(), true)
    expect(screen.getByLabelText(/geoPersistencePanel.table/)).toBeDisabled()
  })

  it('shows no details for a table that the storage no longer has', () => {
    renderPanel({ tableId: 'table-removed' })
    expect(screen.queryByText('geoPersistencePanel.details')).not.toBeInTheDocument()
  })
})
