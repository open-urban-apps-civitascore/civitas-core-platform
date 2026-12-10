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
})
