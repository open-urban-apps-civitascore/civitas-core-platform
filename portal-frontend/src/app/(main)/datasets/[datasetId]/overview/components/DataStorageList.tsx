'use client'

import { useTranslations } from 'next-intl'
import { useMemo } from 'react'

import { DataSink } from '@/types/datasinks'
import { NamedApi } from '@/types/namedApis'
import { apisOfDataSink } from '@/utils/dataStorages'

import { ApiCard } from './ApiCard'
import { DataStorageCard } from './DataStorageCard'

interface DataStorageListProps {
  datasetId: string
  dataSinks: DataSink[]
  apis: NamedApi[]
  canEdit: boolean
  canView: boolean
  isOpenDataAccess: boolean
}

export const DataStorageList = ({ datasetId, dataSinks, apis, canEdit, canView, isOpenDataAccess }: DataStorageListProps) => {
  const t = useTranslations('datasets.overview.completion.dataFlow.storages')

  // APIs the backend is expected to prevent, but the list never hides data: any API that no storage
  // exposes is shown in a rest list below the storages.
  const apisWithoutStorage = useMemo(() => {
    const shownSlugs = new Set(dataSinks.flatMap(dataSink => apisOfDataSink(dataSink, apis).map(api => api.slug)))
    return apis.filter(api => !shownSlugs.has(api.slug))
  }, [dataSinks, apis])

  return (
    <div className="py-3">
      <h4 className="font-semibold">{t('title')}</h4>

      {dataSinks.length > 0 ? (
        <div className="flex flex-col gap-4 mt-4">
          {dataSinks.map(dataSink => (
            <DataStorageCard
              key={dataSink.id}
              datasetId={datasetId}
              dataSink={dataSink}
              apis={apis}
              canEdit={canEdit}
              canView={canView}
              isOpenDataAccess={isOpenDataAccess}
            />
          ))}
        </div>
      ) : (
        <div className="mt-4 flex flex-col gap-1 rounded-sm border border-dashed p-6 text-sm font-normal">
          <span>{t('empty')}</span>
          <span className="text-muted-foreground">{t('emptyHint')}</span>
        </div>
      )}

      {apisWithoutStorage.length > 0 && (
        <div className="mt-6 flex flex-col gap-3">
          <h4 className="font-semibold">{t('apisWithoutStorage')}</h4>
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-1 lg:grid-cols-2 xl:grid-cols-3 gap-4">
            {apisWithoutStorage.map(api => (
              <ApiCard
                key={api.slug}
                api={api}
                datasetId={datasetId}
                existingApis={apis}
                canEdit={canEdit}
                canView={canView}
                isOpenDataAccess={isOpenDataAccess}
              />
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
