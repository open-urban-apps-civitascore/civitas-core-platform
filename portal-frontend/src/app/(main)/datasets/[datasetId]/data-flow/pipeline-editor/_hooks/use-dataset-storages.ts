'use client'

import { useParams } from 'next/navigation'
import { useCallback, useMemo } from 'react'

import { useGetDataSinks } from '@/app/services/api/datasets/datasinks/clientRequests'
import { DataSink, DataSinkType } from '@/types/datasinks'
import { activeDataSinkOfType as activeDataSinkOfTypeUtil, dataSinkOfType } from '@/utils/dataStorages'

import { getNodeDef } from '../_config/nodeRegistry'
import type { PipelineNode } from '../_types/pipeline'

/**
 * The Dataset's Data storages for the editor. A sink node refers to the storage of its type (a
 * Dataset has at most one per type), so a node resolves to its storage through the node's registry
 * {@link getNodeDef} `dataSinkType`.
 */
export const useDatasetStorages = () => {
  const params = useParams<{ datasetId: string }>()
  const datasetId = params.datasetId

  const { data, isLoading } = useGetDataSinks(datasetId)
  const isLoaded = data !== undefined
  const dataSinks = useMemo<DataSink[]>(() => data?.data ?? [], [data])

  /** The Data storage a sink node writes into, including one scheduled for deletion; undefined for non-sink nodes. */
  const dataSinkOfNode = useCallback(
    (node: Pick<PipelineNode, 'type'>): DataSink | undefined => {
      const def = getNodeDef(node.type)
      return def?.dataSinkType ? dataSinkOfType(dataSinks, def.dataSinkType) : undefined
    },
    [dataSinks],
  )

  const activeDataSinkOfType = useCallback(
    (type: DataSinkType): DataSink | undefined => activeDataSinkOfTypeUtil(dataSinks, type),
    [dataSinks],
  )

  return { dataSinks, dataSinkOfNode, activeDataSinkOfType, isLoading, isLoaded }
}
