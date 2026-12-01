import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { DATAPOOL_SCOPE_TYPES, Datasource } from '@/types/datasources'

import { DatasourceOverview } from './DatasourceOverview'

vi.mock('next-intl', () => ({
  useTranslations: () =>
    Object.assign((key: string, params?: Record<string, unknown>) => (params ? key + JSON.stringify(params) : key), {
      rich: (key: string) => key,
    }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), refresh: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/datasources/datasource-1',
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() },
}))

vi.mock('@/app/services/api/datasources/clientRequests', () => ({
  useUpdateDatasource: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDatasourceReleased: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useReleaseDatasource: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUnreleaseDatasource: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useTestDatasourceConnection: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useLastConnectionTestRun: () => undefined,
  useDiscardConnectionTestRuns: () => vi.fn(),
}))

vi.mock('@/app/services/api/datapools/clientRequests', () => ({
  useGetDatapools: () => ({ data: undefined, isLoading: false }),
}))

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: () => ({ data: undefined, isFetching: false }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: () => ({ data: undefined, isError: false, refetch: vi.fn() }),
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const datasource: Datasource = {
  id: 'datasource-1',
  name: 'Weather',
  description: null,
  dataSourceStatus: 'DRAFT',
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  dataStructureVersion: null,
  inUse: false,
  inUseByReleased: false,
  datapoolScope: { type: DATAPOOL_SCOPE_TYPES.NONE },
  connector: {
    connectorType: 'HTTP',
    baseUrl: 'https://api.example.org',
    authentication: { type: 'NONE' },
    apiCalls: [
      { name: 'stations', method: 'GET', path: '/stations' },
      { name: 'archive', method: 'GET', path: '/archive' },
    ],
  },
}

const renderOverview = () =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <DatasourceOverview datasource={datasource} initialAssignments={[]} />
    </QueryClientProvider>,
  )

const openTab = (label: string) => fireEvent.click(screen.getByRole('tab', { name: label }))

describe('DatasourceOverview navigation from the Data structure tab', () => {
  beforeEach(() => {
    vi.mocked(useGetCurrentUser).mockReturnValue({
      data: {
        username: 'current',
        assignments: [
          {
            scopeType: 'TENANT',
            scopeId: null,
            permissions: [PERMISSION_NAMES.DATASTRUCTURE_READ, PERMISSION_NAMES.DATASOURCE_UPDATE],
          },
        ],
      },
    } as unknown as ReturnType<typeof useGetCurrentUser>)
  })

  it('opens the clicked API call in the API calls tab, and only once', () => {
    renderOverview()
    openTab('datasources.tabs.dataStructure')

    const usage = screen.getByTestId('datastructureUsage')
    fireEvent.click(within(usage).getByRole('button', { name: /archive/ }))

    expect(screen.getByRole('button', { name: /^[A-Z]+ archive/ })).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('button', { name: /^[A-Z]+ stations/ })).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(screen.getByRole('button', { name: /^[A-Z]+ archive/ }))
    openTab('datasources.tabs.basicInfo')
    openTab('datasources.tabs.apiCalls')

    expect(screen.getByRole('button', { name: /^[A-Z]+ archive/ })).toHaveAttribute('aria-expanded', 'false')
  })
})
