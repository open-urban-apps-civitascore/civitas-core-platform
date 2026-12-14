import { notFound } from 'next/navigation'
import { vi } from 'vitest'

import { getVisualization } from '@/app/services/api/visualizations/serverRequests'

import VisualizationDetailPage from './page'

vi.mock('next/navigation', () => ({
  notFound: vi.fn(() => {
    throw new Error('NEXT_NOT_FOUND')
  }),
}))

vi.mock('@/app/services/api/visualizations/serverRequests', () => ({
  getVisualization: vi.fn(),
}))

vi.mock('../components/VisualizationConfigPage', () => ({
  VisualizationConfigPage: () => null,
}))

const params = Promise.resolve({ datasetId: 'dataset-1', visualizationId: 'dashboard-1' })

describe('VisualizationDetailPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows the 404 page when the dashboard does not exist', async () => {
    vi.mocked(getVisualization).mockResolvedValue(null)

    await expect(VisualizationDetailPage({ params })).rejects.toThrow('NEXT_NOT_FOUND')
    expect(notFound).toHaveBeenCalled()
  })

  it('passes other errors to the error boundary instead of the 404 page', async () => {
    vi.mocked(getVisualization).mockRejectedValue(new Error('An error occurred while fetching visualization.'))

    await expect(VisualizationDetailPage({ params })).rejects.toThrow('An error occurred while fetching visualization.')
    expect(notFound).not.toHaveBeenCalled()
  })
})
