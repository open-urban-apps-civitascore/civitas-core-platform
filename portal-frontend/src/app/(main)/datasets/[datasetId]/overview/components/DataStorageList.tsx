'use client'

import { useTranslations } from 'next-intl'
import { useMemo, useRef } from 'react'

import { Button } from '@/components/ui/button'
import type { PipelineBasicInfo } from '@/types/datasets'
import { DataSink } from '@/types/datasinks'
import { NamedApi } from '@/types/namedApis'
import { apisOfDataSink } from '@/utils/dataStorages'

import { CreateDataStorageMenu } from '../../components/data-storage/CreateDataStorageMenu'
import { ApiCard } from './ApiCard'
import { DataStorageCard } from './DataStorageCard'

interface DataStorageListProps {
  datasetId: string
  dataSinks: DataSink[]
  isLoaded: boolean
  isLoadError: boolean
  onRetry: () => void
  apis: NamedApi[]
  canEditApis: boolean
  canViewApis: boolean
  canCreateStorage: boolean
  canEditStorages: boolean
  isOpenDataAccess: boolean
  pipelines: PipelineBasicInfo[]
}

export const DataStorageList = (props: DataStorageListProps) => {
  const {
    datasetId,
    dataSinks,
    isLoaded,
    isLoadError,
    onRetry,
    apis,
    canEditApis,
    canViewApis,
    canCreateStorage,
    canEditStorages,
    isOpenDataAccess,
    pipelines,
  } = props
  const t = useTranslations('datasets.overview.completion.dataFlow.storages')
  const tCommon = useTranslations('common')
  const titleRef = useRef<HTMLHeadingElement>(null)

  // The backend should prevent an API without a storage; the list still shows it.
  const apisWithoutStorage = useMemo(() => {
    const shownSlugs = new Set(dataSinks.flatMap(dataSink => apisOfDataSink(dataSink, apis).map(api => api.slug)))
    return apis.filter(api => !shownSlugs.has(api.slug))
  }, [dataSinks, apis])

  const renderStorages = () =>
    dataSinks.length > 0 ? (
      <div className="flex flex-col gap-4 mt-4">
        {dataSinks.map(dataSink => (
          <DataStorageCard
            key={dataSink.id}
            datasetId={datasetId}
            dataSink={dataSink}
            apis={apis}
            canEdit={canEditApis}
            canView={canViewApis}
            canEditStorage={canEditStorages}
            isOpenDataAccess={isOpenDataAccess}
            pipelines={pipelines}
            fallbackFocusRef={titleRef}
          />
        ))}
      </div>
    ) : (
      <div className="mt-4 flex flex-col gap-1 rounded-sm border border-dashed p-6 text-sm font-normal">
        <span>{t('empty')}</span>
        <span className="text-muted-foreground">{t('emptyHint')}</span>
      </div>
    )

  return (
    <div className="mt-6 py-3">
      <div className="flex items-center justify-between gap-4">
        <h4 ref={titleRef} tabIndex={-1} className="font-semibold outline-none">
          {t('title')}
        </h4>
        {canCreateStorage && (
          <CreateDataStorageMenu
            datasetId={datasetId}
            dataSinks={dataSinks}
            fallbackFocusRef={titleRef}
            variant="header"
          />
        )}
      </div>

      {isLoaded && renderStorages()}
      {!isLoaded && isLoadError && (
        <div className="mt-4 flex items-center gap-4 text-sm" role="alert" data-testid="dataStorageLoadError">
          <span>{t('loadError')}</span>
          <Button type="button" variant="outline" size="sm" onClick={onRetry}>
            {tCommon('errors.tryAgain')}
          </Button>
        </div>
      )}

      {isLoaded && apisWithoutStorage.length > 0 && (
        <div className="mt-6 flex flex-col gap-3">
          <h4 className="font-semibold">{t('apisWithoutStorage')}</h4>
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-1 lg:grid-cols-2 xl:grid-cols-3 gap-4">
            {apisWithoutStorage.map(api => (
              <ApiCard
                key={api.slug}
                api={api}
                datasetId={datasetId}
                existingApis={apis}
                canEdit={canEditApis}
                canView={canViewApis}
                isOpenDataAccess={isOpenDataAccess}
              />
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
