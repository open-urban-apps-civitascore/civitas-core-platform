'use client'

import { useTranslations } from 'next-intl'
import { useEffect, useMemo, useRef } from 'react'
import { toast } from 'sonner'

import { DataSourceNodeData } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_types/nodes'
import {
  PIPELINE_NODE_TYPES,
  PipelineOutputDTO,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_types/pipeline'
import { useGetDatasources } from '@/app/services/api/datasources/clientRequests'
import { useGetPipelines } from '@/app/services/api/pipelines/clientRequests'
import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { Button } from '@/components/ui/button'
import { useDataSinkRemovalState } from '@/hooks/use-data-sink-removal-state'
import { usePermissions } from '@/hooks/use-permissions'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { PipelineBasicInfo } from '@/types/datasets'
import { DATASINK_TYPES } from '@/types/datasinks'

import { PipelineCard } from './PipelineCard'

const REMOVAL_STATE_LOAD_FAILED_TOAST_ID = 'pipeline-list-removal-state-load-failed'

const getPipelineBadges = (dto: PipelineOutputDTO, datasourceConnectors: Map<string, string>): string[] => {
  const nodes = dto.styles?.nodes ?? []
  const connectors = new Set<string>()

  for (const node of nodes) {
    if (node.type === PIPELINE_NODE_TYPES.DataSource) {
      const data = node.data as DataSourceNodeData
      const connector =
        data.entityMetadata?.connector ?? (data.entityId ? datasourceConnectors.get(data.entityId) : undefined)
      if (connector) connectors.add(connector)
    }
  }

  const badges = Array.from(connectors)
  if (nodes.some(node => node.type === PIPELINE_NODE_TYPES.Frost)) {
    badges.push(DATASINK_TYPES.FROST)
  }
  if (nodes.some(node => node.type === PIPELINE_NODE_TYPES.GeoPersistence)) {
    badges.push(DATASINK_TYPES.POSTGIS)
  }
  if (nodes.some(node => node.type === PIPELINE_NODE_TYPES.NgsiLd)) {
    badges.push(DATASINK_TYPES.NGSI_LD)
  }

  return badges
}

interface PipelineListProps {
  datasetId: string
  pipelines: PipelineBasicInfo[]
  canCreatePipeline: boolean
  canDeletePipeline: boolean
}

export const PipelineList = ({ datasetId, pipelines, canCreatePipeline, canDeletePipeline }: PipelineListProps) => {
  const t = useTranslations('datasets.overview.completion.dataFlow.pipelines')
  const { hasPermission } = usePermissions()
  const canReadDatasources = hasPermission(PERMISSION_NAMES.DATASOURCE_READ)
  const { data: pipelinesData } = useGetPipelines(datasetId)
  const { data: datasourcesData } = useGetDatasources({ isEnabled: canReadDatasources })
  const seenErrors = useRef(new Set<string>())
  const { isLoadingError: isRemovalStateLoadingError } = useDataSinkRemovalState(datasetId)
  const isDeleteUnavailable = canDeletePipeline && isRemovalStateLoadingError

  useEffect(() => {
    if (isDeleteUnavailable) toast.error(t('messages.deleteUnavailable'), { id: REMOVAL_STATE_LOAD_FAILED_TOAST_ID })
  }, [isDeleteUnavailable, t])

  useEffect(() => {
    for (const pipeline of pipelines) {
      const status = pipeline.runtimeStatus
      if (status?.state !== 'ERROR') continue
      const key = `${pipeline.id}:${status.lastEventId ?? status.occurredAt ?? status.message ?? 'error'}`
      if (seenErrors.current.has(key)) continue
      seenErrors.current.add(key)
      toast.error(
        t('errorToast', {
          name: pipeline.name,
          message: status.message ?? t('unknownError'),
        }),
      )
    }
  }, [pipelines, t])

  const datasourceConnectors = useMemo(() => {
    const map = new Map<string, string>()
    for (const ds of datasourcesData?.data ?? []) {
      if (ds.connector) map.set(ds.id, ds.connector.connectorType)
    }
    return map
  }, [datasourcesData?.data])

  const badgesByPipelineId = useMemo(() => {
    const map = new Map<string, string[]>()
    for (const dto of pipelinesData?.data ?? []) {
      map.set(dto.id, getPipelineBadges(dto, datasourceConnectors))
    }
    return map
  }, [pipelinesData?.data, datasourceConnectors])

  return (
    <div className="py-3 mb-6">
      <div className="flex items-center justify-between gap-4">
        <h4 className="font-semibold">{t('title')}</h4>
        {canCreatePipeline && (
          <Button asChild variant="outline">
            <GuardedLink href={`/datasets/${datasetId}/data-flow/pipeline-editor`}>{t('addButton')}</GuardedLink>
          </Button>
        )}
      </div>

      {pipelines.length > 0 ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-1 lg:grid-cols-2 xl:grid-cols-3 gap-4 mt-4">
          {pipelines.map(pipeline => (
            <PipelineCard
              key={pipeline.id}
              datasetId={datasetId}
              pipeline={pipeline}
              badges={badgesByPipelineId.get(pipeline.id) ?? []}
              canDelete={canDeletePipeline}
            />
          ))}
        </div>
      ) : (
        <p className="mt-4 text-sm font-normal">{t('empty')}</p>
      )}
    </div>
  )
}
