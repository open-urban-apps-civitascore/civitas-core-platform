import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES, DataSinkStatus } from '@/types/datasinks'

import type { GeoPersistenceNodeData } from '../../../_types/nodes'
import { GeoPersistencePanel } from './GeoPersistencePanel'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const { mockPermissions } = vi.hoisted(() => ({
  mockPermissions: { canEditDataStorages: true, canReadDatastructures: true },
}))
vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => mockPermissions,
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal', () => ({
  DataModelImportModal: () => null,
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
  parseCompositeKey: () => null,
  useDatastructureVersionInfo: (...args: unknown[]) => mockVersionInfo(...args),
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.setPointerCapture = vi.fn()
  Element.prototype.releasePointerCapture = vi.fn()
  Element.prototype.scrollIntoView = vi.fn()
})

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

const tableSelect = () => screen.getByRole('combobox')
const openSelect = () => userEvent.click(tableSelect())

describe('GeoPersistencePanel', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockActiveDataSinkOfType.mockReturnValue(storage)
    mockVersionInfo.mockReturnValue({ name: 'Test Structure', versionNumber: '1.0.0', status: 'AVAILABLE' })
    mockPermissions.canEditDataStorages = true
    mockPermissions.canReadDatastructures = true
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

  it('offers the active tables and sets the id of the chosen one', async () => {
    const onUpdate = vi.fn()
    renderPanel({}, onUpdate)
    await openSelect()
    expect(screen.queryByRole('option', { name: 'archived' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('option', { name: 'rivers' }))

    expect(onUpdate).toHaveBeenCalledWith({ tableId: 'table-2', configured: true })
  })

  describe('create another table', () => {
    it('opens the edit modal of the storage with a new table block and keeps the node value', async () => {
      const onUpdate = vi.fn()
      renderPanel({ tableId: 'table-1', configured: true }, onUpdate)
      await openSelect()
      await userEvent.click(screen.getByRole('option', { name: 'geoPersistencePanel.createTable' }))

      expect(screen.getByRole('heading', { name: 'modal.editTitle' })).toBeInTheDocument()
      expect(screen.getAllByTestId(/^geoTableBlock-/)).toHaveLength(3)
      expect(onUpdate).not.toHaveBeenCalled()
    })

    it('gives the focus back to the select when the modal closes', async () => {
      renderPanel({ tableId: 'table-1', configured: true })
      await openSelect()
      await userEvent.click(screen.getByRole('option', { name: 'geoPersistencePanel.createTable' }))
      await userEvent.click(screen.getByRole('button', { name: 'cancel' }))

      await waitFor(() => expect(tableSelect()).toHaveFocus())
    })

    it('is set apart from the tables by a separator', async () => {
      renderPanel()
      await openSelect()
      expect(document.querySelector('[data-slot="select-separator"]')).toBeInTheDocument()
    })

    it('is offered without a separator while the storage has no active table yet', async () => {
      mockActiveDataSinkOfType.mockReturnValue({ ...storage, configuration: { tables: [], entityTypes: [] } })
      renderPanel()
      await openSelect()
      expect(screen.getByRole('option', { name: 'geoPersistencePanel.createTable' })).toBeInTheDocument()
      expect(document.querySelector('[data-slot="select-separator"]')).not.toBeInTheDocument()
    })

    it('offers a table that the storage gets later without choosing it', async () => {
      const onUpdate = vi.fn()
      const { rerender } = renderPanel({ tableId: 'table-1', configured: true }, onUpdate)
      mockActiveDataSinkOfType.mockReturnValue({
        ...storage,
        configuration: {
          ...storage.configuration,
          tables: [...storage.configuration.tables, table('table-3', 'lakes')],
        },
      })
      rerender(
        <QueryClientProvider client={new QueryClient()}>
          <GeoPersistencePanel
            data={{ ...nodeData, tableId: 'table-1', configured: true }}
            onUpdate={onUpdate}
            isLocked={false}
          />
        </QueryClientProvider>,
      )
      await openSelect()

      expect(screen.getByRole('option', { name: 'lakes' })).toBeInTheDocument()
      expect(onUpdate).not.toHaveBeenCalled()
    })

    it('is not offered without the right to edit storages', async () => {
      mockPermissions.canEditDataStorages = false
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'geoPersistencePanel.createTable' })).not.toBeInTheDocument()
    })

    it('is not offered without the right to read Data structures', async () => {
      mockPermissions.canReadDatastructures = false
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'geoPersistencePanel.createTable' })).not.toBeInTheDocument()
    })

    it('is not offered while the Dataset has no active Geospatial storage', async () => {
      mockActiveDataSinkOfType.mockReturnValue(undefined)
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'geoPersistencePanel.createTable' })).not.toBeInTheDocument()
    })
  })

  it.each([
    [false, 'notConfigured'],
    [true, 'configured'],
  ])('shows the configuration status next to the selection (configured: %s)', (configured, text) => {
    renderPanel({ configured })
    expect(screen.getByText(text)).toBeInTheDocument()
  })
})
