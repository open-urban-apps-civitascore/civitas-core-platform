import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderHook } from '@testing-library/react'
import { PropsWithChildren } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { apiRequest } from '../../request/apiRequest'
import { useDeleteDataSink } from './clientRequests'

vi.mock('../../request/apiRequest', () => ({
  apiRequest: vi.fn(),
  apiRequestAllPages: vi.fn(),
}))

describe('useDeleteDataSink', () => {
  let queryClient: QueryClient
  const wrapper = ({ children }: PropsWithChildren) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  )

  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(apiRequest).mockResolvedValue({ data: undefined } as never)
    queryClient = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
  })

  it('confirms the data loss in the query when asked to', async () => {
    const { result } = renderHook(() => useDeleteDataSink(), { wrapper })
    await result.current.mutateAsync({ datasetId: 'dataset-1', dataSinkId: 'sink-1', isDataLossConfirmed: true })

    const request = vi.mocked(apiRequest).mock.calls[0][0]
    expect(request).toMatchObject({ method: 'DELETE', endpoint: '/datasets/dataset-1/datasinks/sink-1' })
    expect(request.params?.toString()).toBe('confirmDataLoss=true')
  })

  it('sends no query without the confirmation', async () => {
    const { result } = renderHook(() => useDeleteDataSink(), { wrapper })
    await result.current.mutateAsync({ datasetId: 'dataset-1', dataSinkId: 'sink-1' })

    expect(vi.mocked(apiRequest).mock.calls[0][0].params).toBeUndefined()
  })

  it('reloads the data sinks of the dataset', async () => {
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
    const { result } = renderHook(() => useDeleteDataSink(), { wrapper })
    await result.current.mutateAsync({ datasetId: 'dataset-1', dataSinkId: 'sink-1' })

    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasinks', 'dataset-1'] })
  })
})
