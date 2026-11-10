import { useMutation, useQueryClient } from '@tanstack/react-query'
import { AxiosError } from 'axios'

import { DATASINKS_QUERY_KEY } from '@/app/services/api/datasets/datasinks/clientRequests'
import { apiRequest, ApiServiceResponse } from '@/app/services/api/request/apiRequest'
import { useCreateMutation } from '@/hooks/use-create-mutation'
import { useDataQuery } from '@/hooks/use-data-query'
import { useDeleteMutation } from '@/hooks/use-delete-mutation'
import { useUpdateMutation } from '@/hooks/use-update-mutation'
import { GetItemInput, GetListInput } from '@/types/common'
import {
  Dataset,
  DatasetCreateApiData,
  DatasetMoveApiData,
  DatasetPatchApiData,
  DatasetUpdateApiData,
} from '@/types/datasets'
import { NamedApi, NamedApiPayload } from '@/types/namedApis'

export const DATASETS_QUERY_KEY = 'datasets'

// A Data pool change goes through the move endpoint, the save endpoints reject datapoolId
const withoutDatapoolId = <T extends { datapoolId?: unknown }>(body: T): Omit<T, 'datapoolId'> => {
  const { datapoolId: _datapoolId, ...rest } = body
  return rest
}

export const useGetDataset = ({ id, isEnabled }: GetItemInput) =>
  useDataQuery<Dataset>({
    id,
    key: DATASETS_QUERY_KEY,
    isEnabled,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while loading dataset.',
  })

export const useGetDatasets = ({ params, isEnabled }: GetListInput = {}) =>
  useDataQuery<Dataset[]>({
    key: DATASETS_QUERY_KEY,
    params,
    isEnabled,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while loading datasets.',
  })

export const useCreateDataset = () =>
  useCreateMutation<Dataset, DatasetCreateApiData>({
    key: DATASETS_QUERY_KEY,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occured while creating dataset',
  })

export const useUpdateDataset = () =>
  useUpdateMutation<Dataset, DatasetUpdateApiData>({
    method: 'PUT',
    key: DATASETS_QUERY_KEY,
    transformBody: withoutDatapoolId,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occured while updating dataset',
  })

export const usePatchDataset = () =>
  useUpdateMutation<Dataset, DatasetPatchApiData>({
    method: 'PATCH',
    key: DATASETS_QUERY_KEY,
    transformBody: withoutDatapoolId,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occured while updating dataset',
  })

export const useDeleteDataset = () =>
  useDeleteMutation({
    key: DATASETS_QUERY_KEY,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while deleting the dataset.',
  })

type CreateNamedApiInput = {
  datasetId: string
  api: NamedApiPayload
  existingApis: NamedApi[]
}

// PATCH /datasets/{id} merges namedApis by slug (backend PR #1315). No dedicated POST endpoint exists,
// so create-on-dataset goes through PATCH while presenting a standard create-mutation shape to callers.
export const useCreateNamedApi = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<Dataset>, AxiosError, CreateNamedApiInput>({
    mutationFn: ({ datasetId, api, existingApis }) => {
      const existingInputs: NamedApiPayload[] = existingApis.map(a => ({
        name: a.name,
        slug: a.slug,
        standard: a.standard,
        version: a.version,
        description: a.description,
      }))
      return apiRequest<Dataset>({
        method: 'PATCH',
        endpoint: `/datasets/${datasetId}`,
        headers: { 'x-api-request': 'true' },
        data: { namedApis: [...existingInputs, api] },
        errorMessage: 'An error occurred while creating the API.',
      })
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
    },
    onError: error => {
      console.error('Error creating named API:', error.message)
    },
  })
}

const useDatasetTransition = (action: 'stage' | 'unstage' | 'release' | 'unrelease') => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<Dataset>, unknown, string>({
    mutationFn: (id: string) =>
      apiRequest<Dataset>({
        method: 'POST',
        endpoint: `/datasets/${id}/${action}`,
        headers: { 'x-api-request': 'true' },
        errorMessage: `An error occurred while trying to ${action} dataset`,
      }),
    onSuccess: (_data, id) => {
      queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
      // After provisioning and back in DRAFT the pipeline editor needs the final `provisioned` flag of the sinks.
      if (action === 'unstage') queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, id] })
    },
    onError: error => {
      console.error(`Error during ${action}:`, (error as Error).message)
    },
  })
}

export const useStageDataset = () => useDatasetTransition('stage')
export const useUnstageDataset = () => useDatasetTransition('unstage')
export const useReleaseDataset = () => useDatasetTransition('release')
export const useUnreleaseDataset = () => useDatasetTransition('unrelease')

export const useMoveDataset = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<Dataset>, unknown, DatasetMoveApiData>({
    mutationFn: ({ id, datapoolId }: DatasetMoveApiData) =>
      apiRequest<Dataset>({
        method: 'POST',
        endpoint: `/datasets/${id}/move`,
        headers: { 'x-api-request': 'true' },
        data: { datapoolId },
        errorMessage: 'An error occurred while moving dataset',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
    },
    onError: error => {
      console.error('Error moving dataset:', (error as Error).message)
    },
  })
}

export const useUpdateReadyDatasetMeta = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<Dataset>, unknown, DatasetUpdateApiData>({
    mutationFn: ({ id, ...body }: DatasetUpdateApiData) =>
      apiRequest<Dataset>({
        method: 'PATCH',
        endpoint: `/datasets/${id}/ready/meta`,
        headers: { 'x-api-request': 'true' },
        data: withoutDatapoolId(body),
        errorMessage: 'An error occurred while updating ready dataset metadata',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
    },
    onError: error => {
      console.error('Error updating ready dataset metadata:', (error as Error).message)
    },
  })
}

export const useUpdateReleasedDatasetMeta = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<Dataset>, unknown, DatasetUpdateApiData>({
    mutationFn: ({ id, ...body }: DatasetUpdateApiData) =>
      apiRequest<Dataset>({
        method: 'PATCH',
        endpoint: `/datasets/${id}/released/meta`,
        headers: { 'x-api-request': 'true' },
        data: withoutDatapoolId(body),
        errorMessage: 'An error occurred while updating released dataset metadata',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
    },
    onError: error => {
      console.error('Error updating released dataset metadata:', (error as Error).message)
    },
  })
}
