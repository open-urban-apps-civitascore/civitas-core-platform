import { queryOptions, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AxiosError } from 'axios'

import { apiRequest, apiRequestAllPages, type ApiServiceResponse } from '@/app/services/api/request/apiRequest'
import { GetListInput } from '@/types/common'
import { CreateDataSinkInput, DataSink, DeleteDataSinkInput, UpdateDataSinkInput } from '@/types/datasinks'

export const DATASINKS_QUERY_KEY = 'datasinks'

/** Query params that confirm discarding provisioned data; undefined when not confirmed. */
const confirmDataLossParams = (isConfirmed = false): URLSearchParams | undefined =>
  isConfirmed ? new URLSearchParams({ confirmDataLoss: 'true' }) : undefined

/** Loads every Data sink of the Dataset. */
export const dataSinksQueryOptions = (datasetId: string) =>
  queryOptions<ApiServiceResponse<DataSink[]>>({
    queryKey: [DATASINKS_QUERY_KEY, datasetId],
    queryFn: () =>
      apiRequestAllPages<DataSink>({
        endpoint: `/datasets/${datasetId}/datasinks`,
        headers: { 'x-api-request': 'true' },
        errorMessage: 'An error occurred while loading data sinks.',
      }),
  })

export const useGetDataSinks = (datasetId: string, { isEnabled }: Pick<GetListInput, 'isEnabled'> = {}) =>
  useQuery({ ...dataSinksQueryOptions(datasetId), enabled: isEnabled })

export const useCreateDataSink = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<DataSink>, AxiosError, CreateDataSinkInput>({
    mutationFn: ({ datasetId, data }) =>
      apiRequest<DataSink>({
        method: 'POST',
        endpoint: `/datasets/${datasetId}/datasinks`,
        headers: { 'x-api-request': 'true' },
        data,
        errorMessage: 'An error occurred while creating the data sink.',
      }),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, variables.datasetId] })
    },
  })
}

export const useDeleteDataSink = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<void>, AxiosError, DeleteDataSinkInput>({
    mutationFn: ({ datasetId, dataSinkId, isDataLossConfirmed }) =>
      apiRequest<void>({
        method: 'DELETE',
        endpoint: `/datasets/${datasetId}/datasinks/${dataSinkId}`,
        headers: { 'x-api-request': 'true' },
        params: confirmDataLossParams(isDataLossConfirmed),
        errorMessage: 'An error occurred while deleting the data sink.',
      }),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, variables.datasetId] })
    },
  })
}

export const useUpdateDataSink = () => {
  const queryClient = useQueryClient()
  return useMutation<ApiServiceResponse<DataSink>, AxiosError, UpdateDataSinkInput>({
    mutationFn: ({ datasetId, dataSinkId, data, isDataLossConfirmed }) =>
      apiRequest<DataSink>({
        method: 'PUT',
        endpoint: `/datasets/${datasetId}/datasinks/${dataSinkId}`,
        headers: { 'x-api-request': 'true' },
        params: confirmDataLossParams(isDataLossConfirmed),
        data,
        errorMessage: 'An error occurred while updating the data sink.',
      }),
    onSuccess: (_data, variables) => {
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, variables.datasetId] })
    },
  })
}
