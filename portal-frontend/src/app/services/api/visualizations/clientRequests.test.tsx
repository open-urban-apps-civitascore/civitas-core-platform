import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderHook, waitFor } from '@testing-library/react'
import { PropsWithChildren } from 'react'
import { vi } from 'vitest'

import { apiRequestAllPages } from '../request/apiRequest'
import { useGetVisualizations } from './clientRequests'

vi.mock('../request/apiRequest', () => ({
  apiRequest: vi.fn(),
  apiRequestAllPages: vi.fn(),
}))

const validDashboard = {
  id: '11111111-1111-4111-8111-111111111111',
  name: 'Traffic',
  description: null,
  visualizationType: 'DASHBOARD',
  dataSetId: '22222222-2222-4222-8222-222222222222',
  externalDashboardId: '42',
  syncFailed: false,
  syncError: null,
  syncAttempts: 0,
  nextSyncAttemptAt: null,
  released: true,
  standaloneMode: 1,
  showFilters: true,
  filterExpansion: 'DEFAULT',
  createdAt: '2026-12-01T10:00:00',
  modifiedAt: '2026-12-01T10:00:00',
}

const wrapper = ({ children }: PropsWithChildren) => (
  <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    {children}
  </QueryClientProvider>
)

describe('useGetVisualizations', () => {
  it('loads every page of the dataset visualizations', async () => {
    vi.mocked(apiRequestAllPages).mockResolvedValue({ data: [], totalElements: 0, totalPages: 1 })

    const { result } = renderHook(() => useGetVisualizations('dataset-1'), { wrapper })

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(apiRequestAllPages).toHaveBeenCalledWith(
      expect.objectContaining({ endpoint: '/datasets/dataset-1/visualizations' }),
    )
  })

  it('returns the dashboards when the response matches the schema', async () => {
    vi.mocked(apiRequestAllPages).mockResolvedValue({ data: [validDashboard], totalElements: 1, totalPages: 1 })

    const { result } = renderHook(() => useGetVisualizations('dataset-1'), { wrapper })

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(result.current.data?.data).toEqual([validDashboard])
  })

  it('fails when the response does not match the schema', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    vi.mocked(apiRequestAllPages).mockResolvedValue({
      data: [{ ...validDashboard, standaloneMode: 7 }],
      totalElements: 1,
      totalPages: 1,
    })

    const { result } = renderHook(() => useGetVisualizations('dataset-1'), { wrapper })

    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(result.current.data).toBeUndefined()
  })
})
