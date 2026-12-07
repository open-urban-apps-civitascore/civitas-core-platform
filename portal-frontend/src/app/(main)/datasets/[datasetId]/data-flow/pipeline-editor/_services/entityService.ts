/**
 * Entity Service for Pipeline Editor
 *
 * Provides hooks for fetching entities used in pipeline nodes.
 * - DataSources: Uses real API via useGetDatasources()
 *
 */

import { useCallback, useMemo } from 'react'

import { useGetDatasources } from '@/app/services/api/datasources/clientRequests'
import { CONNECTOR_TYPES } from '@/const/connectors'
import { DATASOURCE_FILTER_PARAMS, QUERY_PARAMS } from '@/const/searchParams'
import { HttpApiResponseSchema, type HttpMethod } from '@/types/connectors'
import type { Datasource } from '@/types/datasources'
import { DATAPOOL_SCOPE_TYPES } from '@/types/datasources'

import { isDataSourceNodeData } from '../_types/nodes'
import type { Pipeline } from '../_types/pipeline'

// ============================================================================
// Types
// ============================================================================

/**
 * Generic entity interface for unified handling in EntitySelector.
 *
 */
export interface SelectableEntity {
  id: string
  name: string
  metadata?: Record<string, unknown>
}

/**
 * Return type for entity hooks.
 *
 */
export interface UseEntityResult<T extends SelectableEntity> {
  entities: T[]
  isLoading: boolean
  isFetching: boolean
  isError: boolean
  error: Error | null
  getEntityById: (id: string) => T | undefined
}

const DATASOURCE_PAGE_SIZE = 2000

// ============================================================================
// DataSource Hook (Real API)
// ============================================================================

/**
 * Hook to fetch datasources for the DataSource node.
 * Uses the real datasources API.
 *
 */
export const useDataSourceEntities = (opts?: {
  isEnabled?: boolean
  datapoolId?: string | null
}): UseEntityResult<Datasource> => {
  const isEnabled = opts?.isEnabled ?? true
  const datapoolId = opts?.datapoolId

  const params = useMemo(() => {
    const p = new URLSearchParams()
    p.set(QUERY_PARAMS.pageSize, String(DATASOURCE_PAGE_SIZE))
    if (datapoolId) {
      p.set(DATASOURCE_FILTER_PARAMS.datapoolId, datapoolId)
    } else if (datapoolId === null) {
      p.set(DATASOURCE_FILTER_PARAMS.datapoolScopeType, DATAPOOL_SCOPE_TYPES.ALL)
    }
    return p
  }, [datapoolId])

  const { data: response, isLoading, isFetching, isError, error } = useGetDatasources({ params, isEnabled })

  // Extract the data array from ApiServiceResponse
  const entities = useMemo(() => response?.data ?? [], [response])

  const getEntityById = useCallback(
    (id: string): Datasource | undefined => {
      return entities.find((e: Datasource) => e.id === id)
    },
    [entities],
  )

  return {
    entities,
    isLoading,
    isFetching,
    isError,
    error: error ?? null,
    getEntityById,
  }
}

// ============================================================================
// Entity Conversion Helpers
// ============================================================================

/**
 * Converts a Datasource entity to SelectableEntity format.
 *
 */
export const datasourceToSelectable = (ds: Datasource): SelectableEntity => ({
  id: ds.id,
  name: ds.name,
  metadata: {
    connectorType: ds.connector?.connectorType,
    status: ds.dataSourceStatus,
    description: ds.description,
  },
})

export interface ApiCallSummary {
  id: string
  name: string
  method: HttpMethod
}

// Only a saved API call has an id that a pipeline can name; one without a name cannot be released, so it is left out.
export const apiCallsOf = (datasource: Datasource): ApiCallSummary[] => {
  if (datasource.connector?.connectorType !== CONNECTOR_TYPES.HTTP) return []
  const parsed = HttpApiResponseSchema.safeParse(datasource.connector)
  if (!parsed.success) return []
  return (parsed.data.apiCalls ?? []).flatMap(({ id, name, method }) =>
    id && name.trim() ? [{ id, name, method }] : [],
  )
}

export const apiCallIdsOf = (datasource: Datasource): string[] => apiCallsOf(datasource).map(apiCall => apiCall.id)

export const withCurrentConnectorTypes = (
  pipeline: Pipeline,
  connectorTypeById: ReadonlyMap<string, string>,
): Pipeline => ({
  ...pipeline,
  nodes: pipeline.nodes.map(node => {
    if (!isDataSourceNodeData(node.data) || node.data.entityId === undefined) return node
    const connector = connectorTypeById.get(node.data.entityId)
    if (connector === undefined) return node
    return { ...node, data: { ...node.data, entityMetadata: { ...node.data.entityMetadata, connector } } }
  }),
})
