'use client'

import { useTranslations } from 'next-intl'

interface TablePreviewProps {
  mainTableName: string
}

export const TablePreview = (props: TablePreviewProps) => {
  const { mainTableName } = props
  const t = useTranslations('dataStorages.modal')

  return (
    <div className="flex flex-col gap-2 rounded-sm border bg-muted/50 p-3" data-testid="tablePreview">
      <span className="text-xs text-muted-foreground">{t('previewTitle', { count: 1 })}</span>
      <span className="font-mono text-sm font-semibold">{mainTableName}</span>
    </div>
  )
}
