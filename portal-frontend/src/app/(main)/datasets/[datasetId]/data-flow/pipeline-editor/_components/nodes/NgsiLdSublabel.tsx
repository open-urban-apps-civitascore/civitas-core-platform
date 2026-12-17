'use client'

import { DATASINK_TYPES } from '@/types/datasinks'
import { dataSinkOfType, entityTypeOfId } from '@/utils/dataStorages'

import { useDatasetStorages } from '../../_hooks/use-dataset-storages'
import { isNgsiLdNodeData, type PipelineNodeData } from '../../_types/nodes'

/** The name of the node's entity type under the node's label. */
export const NgsiLdSublabel: React.FC<{ data: PipelineNodeData }> = ({ data }) => {
  const { dataSinks } = useDatasetStorages()
  if (!isNgsiLdNodeData(data) || !data.entityTypeId) return null
  return entityTypeOfId(dataSinkOfType(dataSinks, DATASINK_TYPES.NGSI_LD), data.entityTypeId)?.entityType ?? null
}
