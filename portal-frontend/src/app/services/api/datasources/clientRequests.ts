import { MutationState, useMutation, useMutationState, useQueryClient } from '@tanstack/react-query'
import { AxiosError } from 'axios'
import { useCallback } from 'react'

import { apiRequest, ApiServiceResponse } from '@/app/services/api/request/apiRequest'
import { useCreateMutation } from '@/hooks/use-create-mutation'
import { useDataQuery } from '@/hooks/use-data-query'
import { useDeleteMutation } from '@/hooks/use-delete-mutation'
import { useUpdateMutation } from '@/hooks/use-update-mutation'
import { GetItemInput, GetListInput, WithId } from '@/types/common'
import { ConnectionTestResult, ConnectionTestRunVariables } from '@/types/connectionTest'
import { Datasource, DatasourceCreateData, DatasourceMetaPatchData, DatasourcePatchData } from '@/types/datasources'

const key = 'datasources'

export const useGetDatasources = ({ params, isEnabled }: GetListInput = {}) =>
  useDataQuery<Datasource[]>({
    key,
    params,
    isEnabled,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while loading datasources.',
  })

export const useGetDatasource = ({ id, isEnabled }: GetItemInput) =>
  useDataQuery<Datasource>({
    id,
    key,
    isEnabled,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while loading datasource.',
  })

export const useCreateDatasource = () =>
  useCreateMutation<Datasource, DatasourceCreateData>({
    key,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while creating datasource',
  })

export const useUpdateDatasource = () =>
  useUpdateMutation<Datasource, DatasourcePatchData>({
    method: 'PATCH',
    key,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while updating datasource',
  })

export const useUpdateDatasourceReleased = () =>
  useUpdateMutation<Datasource, DatasourceMetaPatchData>({
    method: 'PATCH',
    key,
    endpoint: ({ id }) => `/datasources/${id}/released/meta`,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while updating datasource',
  })

export const useReleaseDatasource = () =>
  useCreateMutation<Datasource, WithId>({
    key,
    endpoint: ({ id }) => `/datasources/${id}/release`,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while releasing datasource',
  })

export const useUnreleaseDatasource = () =>
  useCreateMutation<Datasource, WithId>({
    key,
    endpoint: ({ id }) => `/datasources/${id}/unrelease`,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while unreleasing datasource',
  })

export type ConnectionTestRun = MutationState<
  ApiServiceResponse<ConnectionTestResult>,
  AxiosError,
  ConnectionTestRunVariables
>

const connectionTestKey = (id: string) => [key, id, 'connection-test']

export const useTestDatasourceConnection = (id: string) =>
  useMutation<ApiServiceResponse<ConnectionTestResult>, AxiosError, ConnectionTestRunVariables>({
    mutationKey: connectionTestKey(id),
    mutationFn: ({ input }) =>
      apiRequest<ConnectionTestResult>({
        method: 'POST',
        endpoint: `/datasources/${id}/connection-test`,
        headers: { 'x-api-request': 'true' },
        data: input,
        errorMessage: 'An error occurred while testing the connection',
      }),
  })

// Each API call of an HTTP connector keeps its own last run; a connector without API calls keeps one last run.
export const useLastConnectionTestRun = (id: string, apiCall?: string): ConnectionTestRun | undefined => {
  const runs = useMutationState({
    filters: { mutationKey: connectionTestKey(id), exact: true },
    select: mutation => mutation.state as ConnectionTestRun,
  })
  return runs.filter(run => run.variables?.input.apiCall === apiCall).at(-1)
}

export const useDiscardConnectionTestRuns = (id: string) => {
  const queryClient = useQueryClient()
  return useCallback(
    (apiCall?: string) => {
      const cache = queryClient.getMutationCache()
      const runs = cache.findAll({ mutationKey: connectionTestKey(id), exact: true })
      for (const run of runs) {
        const variables = run.state.variables as ConnectionTestRunVariables | undefined
        if (!variables || variables.input.apiCall !== apiCall) continue
        if (run.state.status !== 'pending') cache.remove(run)
        else variables.marker.isOutdated = true
      }
    },
    [queryClient, id],
  )
}

export const useDeleteDatasource = () =>
  useDeleteMutation({
    key,
    headers: { 'x-api-request': 'true' },
    errorMessage: 'An error occurred while deleting datasource',
  })
