import { serverFetch, ServerFetchError } from '@/lib/serverFetch'
import { VisualizationApiResponse } from '@/types/visualizations'

/**
 * Server-side data fetching for visualizations
 * These functions use serverFetch which directly communicates with the backend
 * using NextAuth's auth() to get the access token.
 *
 * IMPORTANT: Only use these in Server Components and Server Actions
 * For client-side requests, use the clientRequests.ts functions instead
 */

const HTTP_NOT_FOUND = 404

/** Returns null when the dashboard does not exist or the user may not see it (404). */
export const getVisualization = async (datasetId: string, visualizationId: string) => {
  try {
    return await serverFetch<VisualizationApiResponse>({
      endpoint: `/datasets/${datasetId}/visualizations/${visualizationId}`,
      method: 'GET',
      isApiBackend: true,
    })
  } catch (error) {
    if (error instanceof ServerFetchError && error.status === HTTP_NOT_FOUND) return null
    console.error(`An error occurred while fetching visualization ${visualizationId}.`, error)
    throw new Error('An error occurred while fetching visualization.')
  }
}
