'use client'

import { useTranslations } from 'next-intl'
import { useCallback } from 'react'

import { getNodeDef } from '../_config/nodeRegistry'
import type { PipelineNode } from '../_types/pipeline'
import { useDatasetStorages } from './use-dataset-storages'

/**
 * Returns the UI name of a node: for a sink node the name of the Dataset's Data storage of its type
 * (the translated type name while no storage exists), for a node with an editable label its own
 * label, else its translated type name.
 */
export const useNodeName = () => {
  const t = useTranslations('pipelineEditor')
  const { dataSinkOfNode } = useDatasetStorages()

  return useCallback(
    (node: Pick<PipelineNode, 'type' | 'data'>): string => {
      const def = getNodeDef(node.type)
      if (def?.dataSinkType) {
        return dataSinkOfNode(node)?.name || t(`nodeTypes.${def.inspectorKey}`)
      }
      return def && !def.hasEditableLabel ? t(`nodeTypes.${def.inspectorKey}`) : node.data.label || node.type
    },
    [t, dataSinkOfNode],
  )
}
