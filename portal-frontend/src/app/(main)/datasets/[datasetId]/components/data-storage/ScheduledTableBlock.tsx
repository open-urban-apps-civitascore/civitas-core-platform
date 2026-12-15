'use client'

import { useTranslations } from 'next-intl'

import { useDatastructureVersionInfo } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { Badge } from '@/components/ui/badge'
import type { DataSinkTable } from '@/types/datasinks'

import { compositeKeyOf } from './dataStorageFormValues'

interface ScheduledTableBlockProps {
  table: DataSinkTable
}

export const ScheduledTableBlock = (props: ScheduledTableBlockProps) => {
  const { table } = props
  const t = useTranslations('dataStorages')
  const { name: dataStructureName } = useDatastructureVersionInfo(
    compositeKeyOf(table.dataStructureVersion) || undefined,
  )

  return (
    <div
      className="flex flex-col gap-2 rounded-md border border-dashed bg-muted/30 p-4"
      data-testid={`scheduledTableBlock-${table.id}`}
    >
      <div className="flex flex-wrap items-center gap-2">
        <h4 className="text-sm font-semibold">{dataStructureName ?? t('modal.tableBlockTitle')}</h4>
        <Badge variant="secondary">{t('status.SCHEDULED_FOR_DELETION')}</Badge>
      </div>
      <span className="font-mono text-sm text-muted-foreground">{table.name}</span>
    </div>
  )
}
