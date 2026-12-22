import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'
import { API_STANDARDS, NamedApi } from '@/types/namedApis'

import { DataStorageCard } from './DataStorageCard'

vi.mock('./ApiCard', () => ({
  ApiCard: ({ api }: { api: NamedApi }) => <div data-testid={`apiCard-${api.slug}`}>{api.name}</div>,
}))

vi.mock('@/components/guarded-link/GuardedLink', () => ({
  GuardedLink: ({ href, children, ...props }: { href: string; children: React.ReactNode }) => (
    <a href={href} {...props}>
      {children}
    </a>
  ),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: { count?: number }) =>
    values?.count === undefined ? key : `${key} ${values.count}`,
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: vi.fn() }),
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useDeleteDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => ({ canReadDatastructures: true }),
}))

let mockNgsiLdEnabled = true
vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: () => ({ isNgsiLdEnabled: mockNgsiLdEnabled }),
}))

const makeDataSink = (overrides: Partial<DataSink> = {}): DataSink =>
  ({
    id: 'sink-1',
    dataSinkType: DATASINK_TYPES.POSTGIS,
    status: DATASINK_STATUS.CONFIGURED,
    name: 'Storage 1',
    description: 'A storage',
    pipelineIds: [],
    inUseByPipeline: false,
    configuration: { tables: [], entityTypes: [] },
    ...overrides,
  }) as DataSink

const owsApi = (overrides: Partial<NamedApi> = {}): NamedApi =>
  ({ id: 'api-1', name: 'My Map', slug: 'my-map', standard: API_STANDARDS.OWS, ...overrides }) as NamedApi

const renderCard = (props: Partial<React.ComponentProps<typeof DataStorageCard>> = {}) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <DataStorageCard
        datasetId="ds-1"
        dataSink={makeDataSink()}
        apis={[]}
        canEdit
        canView
        canEditStorage={false}
        isOpenDataAccess={false}
        pipelines={[]}
        {...props}
      />
    </QueryClientProvider>,
  )

describe('DataStorageCard', () => {
  beforeEach(() => {
    mockNgsiLdEnabled = true
  })

  it('offers the storage menu to a user who may edit storages', () => {
    renderCard({ canEditStorage: true })
    expect(screen.getByRole('button', { name: 'actions.menuLabel' })).toBeInTheDocument()
  })

  it('offers no storage menu without the right to edit storages', () => {
    renderCard({ canEditStorage: false })
    expect(screen.queryByRole('button', { name: 'actions.menuLabel' })).not.toBeInTheDocument()
  })

  it('offers no storage menu for a storage scheduled for deletion', () => {
    renderCard({ canEditStorage: true, dataSink: makeDataSink({ status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }) })
    expect(screen.queryByRole('button', { name: 'actions.menuLabel' })).not.toBeInTheDocument()
  })

  it('names the pipelines that use the storage next to its name', () => {
    const pipelines = [
      { id: 'pipeline-1', name: 'Test Pipeline 1' },
      { id: 'pipeline-2', name: 'Test Pipeline 2' },
    ]
    renderCard({ dataSink: makeDataSink({ pipelineIds: ['pipeline-1'] }), pipelines })
    const usage = screen.getByRole('button', { name: 'inUse' })
    expect(usage).toHaveAccessibleDescription(expect.stringContaining('Test Pipeline 1'))
    expect(usage).not.toHaveAccessibleDescription(expect.stringContaining('Test Pipeline 2'))
    expect(usage).toHaveAccessibleDescription(expect.stringContaining('usage.storageHint'))
  })

  it('shows no usage for a storage that no pipeline uses', () => {
    renderCard()
    expect(screen.queryByRole('button', { name: 'inUse' })).not.toBeInTheDocument()
  })

  it('shows the type, name and description of the storage', () => {
    renderCard({ dataSink: makeDataSink({ name: 'Traffic storage', description: 'Holds traffic data' }) })
    expect(screen.getByText(DATASINK_TYPES.POSTGIS)).toBeInTheDocument()
    expect(screen.getByText('Traffic storage')).toBeInTheDocument()
    expect(screen.getByText('Holds traffic data')).toBeInTheDocument()
  })

  it('shows no status badge for a configured storage', () => {
    renderCard({ dataSink: makeDataSink({ status: DATASINK_STATUS.CONFIGURED }) })
    expect(screen.queryByText('PROVISIONED')).not.toBeInTheDocument()
    expect(screen.queryByText('SCHEDULED_FOR_DELETION')).not.toBeInTheDocument()
  })

  it('shows the provisioned badge for a provisioned Sensor storage', () => {
    renderCard({ dataSink: makeDataSink({ dataSinkType: DATASINK_TYPES.FROST, status: DATASINK_STATUS.PROVISIONED }) })
    expect(screen.getByText('PROVISIONED')).toBeInTheDocument()
  })

  it('counts the provisioned tables of a Geospatial storage in its badge', () => {
    const table = (id: string, status: string) => ({ id, name: id, status }) as DataSink['configuration']['tables'][0]
    const configuration = {
      tables: [
        table('roads', DATASINK_STATUS.PROVISIONED),
        table('lakes', DATASINK_STATUS.PROVISIONED),
        table('rivers', DATASINK_STATUS.CONFIGURED),
      ],
      entityTypes: [],
    }
    renderCard({ dataSink: makeDataSink({ status: DATASINK_STATUS.PROVISIONED, configuration }) })
    expect(screen.getByText('provisionedTables 2')).toBeInTheDocument()
  })

  it('counts the provisioned entity types of an NGSI storage in its badge', () => {
    const entityType = { id: 'et-1', entityType: 'Building', status: DATASINK_STATUS.PROVISIONED }
    const configuration = { tables: [], entityTypes: [entityType] } as unknown as DataSink['configuration']
    renderCard({
      dataSink: makeDataSink({
        dataSinkType: DATASINK_TYPES.NGSI_LD,
        status: DATASINK_STATUS.PROVISIONED,
        configuration,
      }),
    })
    expect(screen.getByText('provisionedEntityTypes 1')).toBeInTheDocument()
  })

  it('shows the scheduled-for-deletion badge for a storage waiting to be deleted', () => {
    renderCard({ dataSink: makeDataSink({ status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }) })
    expect(screen.getByText('SCHEDULED_FOR_DELETION')).toBeInTheDocument()
  })

  it('shows a matching API under the storage and offers no create link then', () => {
    renderCard({ apis: [owsApi()] })
    expect(screen.getByTestId('apiCard-my-map')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'createApi' })).not.toBeInTheDocument()
  })

  it('does not show an API of another standard under the storage', () => {
    const staApi = { id: 'api-2', name: 'Sensors', slug: 'sensors', standard: API_STANDARDS.STA } as NamedApi
    renderCard({ apis: [staApi] })
    expect(screen.queryByTestId('apiCard-sensors')).not.toBeInTheDocument()
  })

  it('offers a create-API link for the matching type when the storage has no API', () => {
    renderCard()
    const link = screen.getByRole('link', { name: 'createApi' })
    expect(link).toHaveAttribute('href', '/datasets/ds-1/apis?type=ows')
  })

  it('offers no create-API link and no API hint when the storage is scheduled for deletion', () => {
    renderCard({ dataSink: makeDataSink({ status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }) })
    expect(screen.queryByRole('link', { name: 'createApi' })).not.toBeInTheDocument()
    expect(screen.queryByText('noApi.POSTGIS')).not.toBeInTheDocument()
  })

  it('still shows the API of a storage scheduled for deletion', () => {
    renderCard({ dataSink: makeDataSink({ status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }), apis: [owsApi()] })
    expect(screen.getByTestId('apiCard-my-map')).toBeInTheDocument()
  })

  it('offers no create-API link without edit permission', () => {
    renderCard({ canEdit: false })
    expect(screen.queryByRole('link', { name: 'createApi' })).not.toBeInTheDocument()
  })

  it('offers no create-API link for an NGSI-LD storage while the NGSI-LD feature is off', () => {
    mockNgsiLdEnabled = false
    renderCard({ dataSink: makeDataSink({ dataSinkType: DATASINK_TYPES.NGSI_LD }) })
    expect(screen.queryByRole('link', { name: 'createApi' })).not.toBeInTheDocument()
  })

  it('offers a create-API link for an NGSI-LD storage while the NGSI-LD feature is on', () => {
    mockNgsiLdEnabled = true
    renderCard({ dataSink: makeDataSink({ dataSinkType: DATASINK_TYPES.NGSI_LD }) })
    expect(screen.getByRole('link', { name: 'createApi' })).toHaveAttribute('href', '/datasets/ds-1/apis?type=ngsi-ld')
  })
})
