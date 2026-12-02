import { vi } from 'vitest'

import { serverFetch, ServerFetchError } from '@/lib/serverFetch'

import { getVisualization } from './serverRequests'

vi.mock('@/lib/serverFetch', async importOriginal => ({
  ...(await importOriginal<typeof import('@/lib/serverFetch')>()),
  serverFetch: vi.fn(),
}))

describe('getVisualization', () => {
  beforeEach(() => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('returns null when the backend answers 404', async () => {
    vi.mocked(serverFetch).mockRejectedValue(new ServerFetchError('Backend responded with status 404', 404))

    await expect(getVisualization('dataset-1', 'dashboard-1')).resolves.toBeNull()
  })

  it.each([403, 500])('throws when the backend answers %i', async status => {
    vi.mocked(serverFetch).mockRejectedValue(new ServerFetchError(`Backend responded with status ${status}`, status))

    await expect(getVisualization('dataset-1', 'dashboard-1')).rejects.toThrow(
      'An error occurred while fetching visualization.',
    )
  })

  it('throws when the backend cannot be reached', async () => {
    vi.mocked(serverFetch).mockRejectedValue(new TypeError('fetch failed'))

    await expect(getVisualization('dataset-1', 'dashboard-1')).rejects.toThrow(
      'An error occurred while fetching visualization.',
    )
  })
})
