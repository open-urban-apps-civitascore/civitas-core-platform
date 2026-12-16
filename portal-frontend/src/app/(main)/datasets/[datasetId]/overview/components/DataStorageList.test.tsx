import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'
import { API_STANDARDS, NamedApi } from '@/types/namedApis'

import { DataStorageList } from './DataStorageList'

vi.mock('./DataStorageCard', () => ({
  DataStorageCard: ({ dataSink }: { dataSink: DataSink }) => (
    <div data-testid={`dataStorageCard-${dataSink.id}`}>{dataSink.name}</div>
  ),
}))

vi.mock('./ApiCard', () => ({
  ApiCard: ({ api }: { api: NamedApi }) => <div data-testid={`apiCard-${api.slug}`}>{api.name}</div>,
}))

vi.mock('../../components/data-storage/CreateDataStorageMenu', () => ({
  CreateDataStorageMenu: () => <div data-testid="createDataStorageMenu" />,
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const makeDataSink = (overrides: Partial<DataSink> = {}): DataSink =>
  ({
    id: 'sink-1',
    dataSinkType: DATASINK_TYPES.POSTGIS,
    status: DATASINK_STATUS.CONFIGURED,
    name: 'Storage 1',
    pipelineIds: [],
    inUseByPipeline: false,
    configuration: { tables: [], entityTypes: [] },
    ...overrides,
  }) as DataSink

const renderList = (props: Partial<React.ComponentProps<typeof DataStorageList>> = {}) =>
  render(
    <DataStorageList
      datasetId="ds-1"
      dataSinks={[]}
      isLoaded
      isLoadError={false}
      onRetry={vi.fn()}
      apis={[]}
      canEditApis
      canViewApis
      canCreateStorage
      canEditStorages={false}
      isOpenDataAccess={false}
      pipelines={[]}
      {...props}
    />,
  )

describe('DataStorageList', () => {
  it('shows the create menu when a storage may be created', () => {
    renderList({ canCreateStorage: true })
    expect(screen.getByTestId('createDataStorageMenu')).toBeInTheDocument()
  })

  it('hides the create menu when no storage may be created', () => {
    renderList({ canCreateStorage: false })
    expect(screen.queryByTestId('createDataStorageMenu')).not.toBeInTheDocument()
  })

  it('shows the empty state when there is no storage', () => {
    renderList({ dataSinks: [] })
    expect(screen.getByText('empty')).toBeInTheDocument()
    expect(screen.getByText('emptyHint')).toBeInTheDocument()
  })

  it('shows a card for each storage', () => {
    renderList({
      dataSinks: [makeDataSink({ id: 'sink-1' }), makeDataSink({ id: 'sink-2', dataSinkType: DATASINK_TYPES.FROST })],
    })
    expect(screen.getByTestId('dataStorageCard-sink-1')).toBeInTheDocument()
    expect(screen.getByTestId('dataStorageCard-sink-2')).toBeInTheDocument()
    expect(screen.queryByText('empty')).not.toBeInTheDocument()
  })

  it('lists an API that no storage exposes in the rest list', () => {
    const orphanApi = { id: 'api-1', name: 'Lonely', slug: 'lonely', standard: API_STANDARDS.STA } as NamedApi
    renderList({ dataSinks: [makeDataSink({ dataSinkType: DATASINK_TYPES.POSTGIS })], apis: [orphanApi] })
    expect(screen.getByText('apisWithoutStorage')).toBeInTheDocument()
    expect(screen.getByTestId('apiCard-lonely')).toBeInTheDocument()
  })

  describe('before the storages are loaded', () => {
    const orphanApi = { id: 'api-1', name: 'Lonely', slug: 'lonely', standard: API_STANDARDS.STA } as NamedApi

    it('shows neither the empty state nor the rest list while the storages load', () => {
      renderList({ isLoaded: false, apis: [orphanApi] })
      expect(screen.queryByText('empty')).not.toBeInTheDocument()
      expect(screen.queryByText('apisWithoutStorage')).not.toBeInTheDocument()
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    })

    it('reports a failed load and retries it', async () => {
      const onRetry = vi.fn()
      renderList({ isLoaded: false, isLoadError: true, onRetry, apis: [orphanApi] })

      expect(screen.getByRole('alert')).toHaveTextContent('loadError')
      expect(screen.queryByText('empty')).not.toBeInTheDocument()
      expect(screen.queryByText('apisWithoutStorage')).not.toBeInTheDocument()
      await userEvent.click(screen.getByRole('button', { name: 'errors.tryAgain' }))
      expect(onRetry).toHaveBeenCalledOnce()
    })
  })

  it('does not list an API in the rest list when a storage exposes it', () => {
    const owsApi = { id: 'api-1', name: 'Map', slug: 'map', standard: API_STANDARDS.OWS } as NamedApi
    renderList({ dataSinks: [makeDataSink({ dataSinkType: DATASINK_TYPES.POSTGIS })], apis: [owsApi] })
    expect(screen.queryByText('apisWithoutStorage')).not.toBeInTheDocument()
    expect(screen.queryByTestId('apiCard-map')).not.toBeInTheDocument()
  })
})
