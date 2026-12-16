import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES, DataSinkStatus } from '@/types/datasinks'

import type { NgsiLdNodeData } from '../../../_types/nodes'
import { NgsiLdPanel } from './NgsiLdPanel'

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

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: () => ({ data: undefined }),
}))

vi.mock('@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal', () => ({
  DataModelImportModal: () => null,
}))

const DATASTRUCTURE_ID = '6f1c2b8e-3a4d-4e5f-9a0b-1c2d3e4f5a6b'
const VERSION_ID = '0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d'

const entityType = (id: string, name: string, status: DataSinkStatus = DATASINK_STATUS.PROVISIONED) => ({
  id,
  dataSinkId: 'sink-ngsi',
  entityType: name,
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
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

const storage: DataSink = {
  id: 'sink-ngsi',
  dataSetId: 'dataset-1',
  name: 'Test Storage 1',
  pipelineIds: [],
  dataSinkType: DATASINK_TYPES.NGSI_LD,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: {
    tables: [],
    entityTypes: [
      entityType('et-1', 'WeatherObserved'),
      entityType('et-2', 'ParkingSpot'),
      entityType('et-gone', 'Archived', DATASINK_STATUS.SCHEDULED_FOR_DELETION),
    ],
  },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
}

const mockActiveDataSinkOfType = vi.fn()
vi.mock('../../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => ({ activeDataSinkOfType: (...args: unknown[]) => mockActiveDataSinkOfType(...args) }),
}))

const mockVersionInfo = vi.fn()
vi.mock('../../../_hooks/use-datastructure-version-info', () => ({
  parseCompositeKey: () => null,
  useDatastructureVersionInfo: (...args: unknown[]) => mockVersionInfo(...args),
}))

// The select is a Radix listbox, and jsdom implements neither pointer capture nor scrollIntoView.
beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.setPointerCapture = vi.fn()
  Element.prototype.releasePointerCapture = vi.fn()
  Element.prototype.scrollIntoView = vi.fn()
})

const nodeData: NgsiLdNodeData = { label: 'NGSI-LD', configured: false, entityType: 'ngsiLd', entityTypeId: '' }

const renderPanel = (
  overrides: Partial<NgsiLdNodeData> = {},
  onUpdate: (data: Partial<NgsiLdNodeData>) => void = vi.fn(),
  isLocked = false,
) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <NgsiLdPanel data={{ ...nodeData, ...overrides }} onUpdate={onUpdate} isLocked={isLocked} />
    </QueryClientProvider>,
  )

const entityTypeSelect = () => screen.getByRole('combobox')
const openSelect = () => userEvent.click(entityTypeSelect())

describe('NgsiLdPanel', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockActiveDataSinkOfType.mockReturnValue(storage)
    mockVersionInfo.mockReturnValue({ name: 'Test Structure', versionNumber: '1.0.0', status: 'AVAILABLE' })
    mockPermissions.canEditDataStorages = true
    mockPermissions.canReadDatastructures = true
  })

  it('reads the NGSI-LD storage of the Dataset', () => {
    renderPanel()
    expect(mockActiveDataSinkOfType).toHaveBeenCalledWith(DATASINK_TYPES.NGSI_LD)
  })

  it('offers the active entity types of the storage', async () => {
    renderPanel()
    await openSelect()
    expect(screen.getByRole('option', { name: 'WeatherObserved' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'ParkingSpot' })).toBeInTheDocument()
    expect(screen.queryByRole('option', { name: 'Archived' })).not.toBeInTheDocument()
  })

  it('sets the id of the chosen entity type and marks the node configured', async () => {
    const onUpdate = vi.fn()
    renderPanel({}, onUpdate)
    await openSelect()
    await userEvent.click(screen.getByRole('option', { name: 'ParkingSpot' }))
    expect(onUpdate).toHaveBeenCalledWith({ entityTypeId: 'et-2', configured: true })
  })

  it('marks the select as invalid while no entity type is chosen', () => {
    renderPanel()
    expect(entityTypeSelect()).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByText('geoPersistencePanel.details')).not.toBeInTheDocument()
  })

  it('shows the data structure of the chosen entity type and links to it', () => {
    renderPanel({ entityTypeId: 'et-1', configured: true })
    expect(entityTypeSelect()).toHaveAttribute('aria-invalid', 'false')
    expect(mockVersionInfo).toHaveBeenCalledWith(`${DATASTRUCTURE_ID}/${VERSION_ID}`)
    expect(screen.getByText('Test Structure')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'open' })).toHaveAttribute(
      'href',
      `/datastructures/${DATASTRUCTURE_ID}?tab=structureDefinition&version=${VERSION_ID}`,
    )
  })

  it('shows no details for an entity type that the storage no longer has', () => {
    renderPanel({ entityTypeId: 'et-removed' })
    expect(screen.queryByText('geoPersistencePanel.details')).not.toBeInTheDocument()
  })

  it('disables the select in a locked panel', () => {
    renderPanel({ entityTypeId: 'et-1' }, vi.fn(), true)
    expect(entityTypeSelect()).toBeDisabled()
  })

  describe('create another entity type', () => {
    it('opens the edit modal of the storage with a new entity type block and keeps the node value', async () => {
      const onUpdate = vi.fn()
      renderPanel({ entityTypeId: 'et-1', configured: true }, onUpdate)
      await openSelect()
      await userEvent.click(screen.getByRole('option', { name: 'ngsiLdPanel.createEntityType' }))

      expect(screen.getByRole('heading', { name: 'modal.editTitle' })).toBeInTheDocument()
      // The three saved entity types come first, then the new block.
      expect(screen.getByTestId('entityTypeBlock-3')).toBeInTheDocument()
      expect(onUpdate).not.toHaveBeenCalled()
    })

    it('gives the focus back to the select when the modal closes', async () => {
      renderPanel({ entityTypeId: 'et-1', configured: true })
      await openSelect()
      await userEvent.click(screen.getByRole('option', { name: 'ngsiLdPanel.createEntityType' }))
      await userEvent.click(screen.getByRole('button', { name: 'cancel' }))

      await waitFor(() => expect(entityTypeSelect()).toHaveFocus())
    })

    it('is not offered without the right to edit storages', async () => {
      mockPermissions.canEditDataStorages = false
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'ngsiLdPanel.createEntityType' })).not.toBeInTheDocument()
    })

    it('is not offered without the right to read Data structures', async () => {
      mockPermissions.canReadDatastructures = false
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'ngsiLdPanel.createEntityType' })).not.toBeInTheDocument()
    })

    it('is not offered while the Dataset has no active NGSI-LD storage', async () => {
      mockActiveDataSinkOfType.mockReturnValue(undefined)
      renderPanel()
      await openSelect()
      expect(screen.queryByRole('option', { name: 'ngsiLdPanel.createEntityType' })).not.toBeInTheDocument()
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
