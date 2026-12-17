'use client'

import { DATASINK_TYPES } from '@/types/datasinks'
import { dataSinkOfType, tableOfId } from '@/utils/dataStorages'

import { useDatasetStorages } from '../../_hooks/use-dataset-storages'
import { isGeoPersistenceNodeData, type PipelineNodeData } from '../../_types/nodes'

/** The name of the node's table under the node's label. */
export const GeoPersistenceSublabel: React.FC<{ data: PipelineNodeData }> = ({ data }) => {
  const { dataSinks } = useDatasetStorages()
  if (!isGeoPersistenceNodeData(data) || !data.tableId) return null
  return tableOfId(dataSinkOfType(dataSinks, DATASINK_TYPES.POSTGIS), data.tableId)?.name ?? null
}
