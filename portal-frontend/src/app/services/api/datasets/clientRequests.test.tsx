import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderHook } from '@testing-library/react'
import { PropsWithChildren } from 'react'
import { vi } from 'vitest'

import { DatasetUpdateApiData } from '@/types/datasets'

import { apiRequest } from '../request/apiRequest'
import {
  useMoveDataset,
  usePatchDataset,
  useUnstageDataset,
  useUpdateDataset,
  useUpdateReadyDatasetMeta,
  useUpdateReleasedDatasetMeta,
} from './clientRequests'

vi.mock('../request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

const wrapper = ({ children }: PropsWithChildren) => (
  <QueryClientProvider client={new QueryClient({ defaultOptions: { mutations: { retry: false } } })}>
    {children}
  </QueryClientProvider>
)

const metaPatch: DatasetUpdateApiData = { id: 'dataset-1', name: 'Name', description: 'Description' }

describe('dataset metadata mutations', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(apiRequest).mockResolvedValue({ data: {} } as never)
  })

  it.each([
    ['ready', useUpdateReadyDatasetMeta],
    ['released', useUpdateReleasedDatasetMeta],
  ])('patches the %s metadata endpoint without the id in the body', async (stage, useMetaMutation) => {
    const { result } = renderHook(() => useMetaMutation(), { wrapper })

    await result.current.mutateAsync(metaPatch)

    expect(apiRequest).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'PATCH',
        endpoint: `/datasets/dataset-1/${stage}/meta`,
        data: { name: 'Name', description: 'Description' },
      }),
    )
  })
})

describe('dataset saves never send datapoolId', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(apiRequest).mockResolvedValue({ data: {} } as never)
  })

  it.each([
    ['PUT', 'update', useUpdateDataset],
    ['PATCH', 'patch', usePatchDataset],
    ['PATCH', 'ready meta', useUpdateReadyDatasetMeta],
    ['PATCH', 'released meta', useUpdateReleasedDatasetMeta],
  ])('%s: %s request body has no datapoolId', async (_method, _name, useSave) => {
    const { result } = renderHook(() => useSave(), { wrapper })

    await result.current.mutateAsync({ ...metaPatch, datapoolId: 'pool-2' })

    expect(apiRequest).toHaveBeenCalledWith(
      expect.objectContaining({ data: { name: 'Name', description: 'Description' } }),
    )
  })
})

describe('dataset transitions', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(apiRequest).mockResolvedValue({ data: {} } as never)
  })

  it('invalidates the data sinks of the dataset after unstage', async () => {
    const queryClient = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
    const { result } = renderHook(() => useUnstageDataset(), {
      wrapper: ({ children }: PropsWithChildren) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      ),
    })

    await result.current.mutateAsync('dataset-1')

    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasinks', 'dataset-1'] })
  })
})

describe('dataset move', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(apiRequest).mockResolvedValue({ data: {} } as never)
  })

  it.each([['pool-1'], [null]])('sends POST /datasets/{id}/move with datapoolId %s', async datapoolId => {
    const { result } = renderHook(() => useMoveDataset(), { wrapper })

    await result.current.mutateAsync({ id: 'dataset-1', datapoolId })

    expect(apiRequest).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'POST',
        endpoint: '/datasets/dataset-1/move',
        data: { datapoolId },
        headers: { 'x-api-request': 'true' },
      }),
    )
  })

  it('invalidates the datasets after a move', async () => {
    const queryClient = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
    const { result } = renderHook(() => useMoveDataset(), {
      wrapper: ({ children }: PropsWithChildren) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      ),
    })

    await result.current.mutateAsync({ id: 'dataset-1', datapoolId: 'pool-1' })

    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasets'] })
  })
})
