import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AxiosError } from 'axios'

import { apiRequest, apiRequestAllPages, ApiServiceResponse } from '@/app/services/api/request/apiRequest'
import {
  CreateVisualizationInput,
  DeleteVisualizationInput,
  toVisualizationPayload,
  UpdateVisualizationInput,
  VisualizationApiResponse,
  VisualizationListApiResponseSchema,
} from '@/types/visualizations'

// The cache key must include datasetId, or switching datasets serves the previous dataset's cached
// list instead of refetching. The mutations below invalidate this key.
/** Loads every visualization of the Dataset, across all pages, and checks the response. */
export const useGetVisualizations = (datasetId: string, isEnabled = true) =>
  useQuery<ApiServiceResponse<VisualizationApiResponse[]>, Error>({
    queryKey: [`datasets/${datasetId}/visualizations`],
    queryFn: async () => {
      const response = await apiRequestAllPages<unknown>({
        endpoint: `/datasets/${datasetId}/visualizations`,
        headers: { 'x-api-request': 'true' },
        errorMessage: 'An error occurred while loading visualizations.',
      })
      const parsed = VisualizationListApiResponseSchema.safeParse(response.data)
      if (!parsed.success) {
        console.error('The visualizations response does not match the expected schema.', parsed.error)
        throw new Error('The visualizations response does not match the expected schema.')
      }
      return { ...response, data: parsed.data }
    },
    enabled: isEnabled,
  })

export const useCreateVisualization = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<VisualizationApiResponse>, AxiosError, CreateVisualizationInput>({
    mutationFn: ({ datasetId, visualization }) =>
      apiRequest<VisualizationApiResponse>({
        method: 'POST',
        endpoint: `/datasets/${datasetId}/visualizations`,
        headers: { 'x-api-request': 'true' },
        data: toVisualizationPayload(visualization),
        errorMessage: 'An error occurred while creating the visualization.',
      }),
    onSuccess: (_data, { datasetId }) => {
      queryClient.invalidateQueries({ queryKey: [`datasets/${datasetId}/visualizations`] })
    },
    onError: error => {
      console.error('Error creating visualization:', error.message)
    },
  })
}

export const useUpdateVisualization = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<VisualizationApiResponse>, AxiosError, UpdateVisualizationInput>({
    mutationFn: ({ datasetId, visualizationId, visualization }) =>
      apiRequest<VisualizationApiResponse>({
        method: 'PUT',
        endpoint: `/datasets/${datasetId}/visualizations/${visualizationId}`,
        headers: { 'x-api-request': 'true' },
        data: toVisualizationPayload(visualization),
        errorMessage: 'An error occurred while updating the visualization.',
      }),
    onSuccess: (_data, { datasetId }) => {
      queryClient.invalidateQueries({ queryKey: [`datasets/${datasetId}/visualizations`] })
    },
    onError: error => {
      console.error('Error updating visualization:', error.message)
    },
  })
}

export const useDeleteVisualization = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<VisualizationApiResponse>, AxiosError, DeleteVisualizationInput>({
    mutationFn: ({ datasetId, visualizationId }) =>
      apiRequest<VisualizationApiResponse>({
        method: 'DELETE',
        endpoint: `/datasets/${datasetId}/visualizations/${visualizationId}`,
        headers: { 'x-api-request': 'true' },
        errorMessage: 'An error occurred while deleting the visualization.',
      }),
    onSuccess: (_data, { datasetId }) => {
      queryClient.invalidateQueries({ queryKey: [`datasets/${datasetId}/visualizations`] })
    },
    onError: error => {
      console.error('Error deleting visualization:', error.message)
    },
  })
}
