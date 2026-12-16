'use client'

import { Database, Lock } from 'lucide-react'
import { useTranslations } from 'next-intl'
import type { RefObject } from 'react'

import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { cn } from '@/lib/utils'
import type { PipelineBasicInfo } from '@/types/datasets'
import { DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'
import { NamedApi } from '@/types/namedApis'
import {
  API_TYPE_QUERY_BY_DATASINK_TYPE,
  apisOfDataSink,
  isActiveDataSink,
  isUsedByPipeline,
} from '@/utils/dataStorages'

import { UsageIndicator } from '../../components/data-storage/UsageIndicator'
import { ApiCard } from './ApiCard'
import { DataStorageMenu } from './DataStorageMenu'

// The line of the first API starts at the heading, the line of any other API at the API before.
const apiLineClassName = (isFirst: boolean, isLast: boolean): string => {
  if (!isLast) return cn('bottom-0', isFirst ? 'top-[-2rem]' : 'top-[-0.75rem]')
  if (isFirst) return 'top-[-2rem] h-[calc(50%+2rem)] rounded-bl-md border-b'
  return 'top-[-0.75rem] h-[calc(50%+0.75rem)] rounded-bl-md border-b'
}

interface DataStorageCardProps {
  datasetId: string
  dataSink: DataSink
  /** All named APIs of the Dataset; the card shows the ones that expose this storage. */
  apis: NamedApi[]
  canEdit: boolean
  canView: boolean
  canEditStorage: boolean
  isOpenDataAccess: boolean
  pipelines: PipelineBasicInfo[]
  fallbackFocusRef?: RefObject<HTMLElement | null>
}

export const DataStorageCard = ({
  datasetId,
  dataSink,
  apis,
  canEdit,
  canView,
  canEditStorage,
  isOpenDataAccess,
  pipelines,
  fallbackFocusRef,
}: DataStorageCardProps) => {
  const t = useTranslations('datasets.overview.completion.dataFlow.storages')
  const tTypes = useTranslations('dataStorages.types')
  const tStatus = useTranslations('dataStorages.status')
  const tStorages = useTranslations('dataStorages')
  const { isNgsiLdEnabled } = usePlatformFeatures()

  const storageApis = apisOfDataSink(dataSink, apis)
  const isActive = isActiveDataSink(dataSink)
  const usingPipelines = pipelines.filter(pipeline => dataSink.pipelineIds.includes(pipeline.id))
  const pipelineNames = usingPipelines.map(pipeline => pipeline.name)
  const isNgsiLd = dataSink.dataSinkType === DATASINK_TYPES.NGSI_LD
  // A storage of a type that NGSI-LD is off for offers no create link.
  const canCreateApi = canEdit && isActive && storageApis.length === 0 && (!isNgsiLd || isNgsiLdEnabled)
  const createApiHref = `/datasets/${datasetId}/apis?type=${API_TYPE_QUERY_BY_DATASINK_TYPE[dataSink.dataSinkType]}`

  const provisionedLabel = () => {
    const { tables, entityTypes } = dataSink.configuration
    const isProvisioned = (item: { status: string }) => item.status === DATASINK_STATUS.PROVISIONED
    if (dataSink.dataSinkType === DATASINK_TYPES.POSTGIS && tables.some(isProvisioned)) {
      return tStatus('provisionedTables', { count: tables.filter(isProvisioned).length })
    }
    if (isNgsiLd && entityTypes.some(isProvisioned)) {
      return tStatus('provisionedEntityTypes', { count: entityTypes.filter(isProvisioned).length })
    }
    return tStatus('PROVISIONED')
  }

  return (
    <div
      className="flex flex-col bg-white border rounded-sm overflow-hidden"
      data-testid={`dataStorageCard-${dataSink.id}`}
    >
      <div className="flex items-start gap-3 p-5">
        <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-muted">
          <Database className="h-5 w-5 text-muted-foreground" />
        </div>

        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <div className="flex items-center gap-2">
            <span className="text-sm font-normal text-muted-foreground">{tTypes(dataSink.dataSinkType)}</span>
            {dataSink.status === DATASINK_STATUS.PROVISIONED && (
              <Badge variant="secondary" className="gap-1">
                <Lock className="h-3 w-3" />
                {provisionedLabel()}
              </Badge>
            )}
            {dataSink.status === DATASINK_STATUS.SCHEDULED_FOR_DELETION && (
              <Badge variant="secondary">{tStatus('SCHEDULED_FOR_DELETION')}</Badge>
            )}
          </div>
          <div className="flex min-w-0 items-center gap-2">
            <span className="font-semibold truncate">{dataSink.name}</span>
            {isUsedByPipeline(dataSink) && (
              <UsageIndicator
                usage={{
                  pipelineNames,
                  hints: [tStorages('usage.storageHint', { count: Math.max(pipelineNames.length, 1) })],
                }}
              />
            )}
          </div>
          {dataSink.description && (
            <span className="text-sm font-normal text-muted-foreground line-clamp-2">{dataSink.description}</span>
          )}
        </div>
        {canEditStorage && isActive && (
          <DataStorageMenu datasetId={datasetId} dataSink={dataSink} fallbackFocusRef={fallbackFocusRef} />
        )}
      </div>

      {(storageApis.length > 0 || isActive) && (
        <>
          <div className="border-t" />

          <div className="py-4 pl-5 pr-4">
            {storageApis.length > 0 ? (
              <div className="flex flex-col gap-3">
                <span className="pl-10 text-sm font-normal text-muted-foreground">{t('apiOfStorage')}</span>
                {storageApis.map((api, index) => (
                  <div key={api.slug} className="relative pl-10">
                    <span
                      aria-hidden
                      className={cn(
                        'pointer-events-none absolute left-2 w-5 border-l',
                        apiLineClassName(index === 0, index === storageApis.length - 1),
                      )}
                    />
                    {index < storageApis.length - 1 && (
                      <span aria-hidden className="pointer-events-none absolute left-2 top-1/2 w-5 border-b" />
                    )}
                    <ApiCard
                      api={api}
                      datasetId={datasetId}
                      existingApis={apis}
                      canEdit={canEdit}
                      canView={canView}
                      isOpenDataAccess={isOpenDataAccess}
                    />
                  </div>
                ))}
              </div>
            ) : (
              <div className="flex flex-col items-start gap-3 rounded-sm border border-dashed p-4">
                <span className="text-sm font-normal text-muted-foreground">{t(`noApi.${dataSink.dataSinkType}`)}</span>
                {canCreateApi && (
                  <Button asChild variant="outline" size="sm">
                    <GuardedLink href={createApiHref} data-testid={`dataStorageCardCreateApi-${dataSink.id}`}>
                      {t('createApi')}
                    </GuardedLink>
                  </Button>
                )}
              </div>
            )}
          </div>
        </>
      )}
    </div>
  )
}
