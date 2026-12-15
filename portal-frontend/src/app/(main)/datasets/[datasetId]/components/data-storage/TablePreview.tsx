'use client'

import { Check } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { Badge } from '@/components/ui/badge'

interface TablePreviewProps {
  mainTableName: string
  isProvisioned?: boolean
}

export const TablePreview = (props: TablePreviewProps) => {
  const { mainTableName, isProvisioned = false } = props
  const t = useTranslations('dataStorages')

  return (
    <div className="flex flex-col gap-2 rounded-sm border bg-muted/50 p-3" data-testid="tablePreview">
      <span className="text-xs text-muted-foreground">
        {t(isProvisioned ? 'modal.previewTitleSaved' : 'modal.previewTitle', { count: 1 })}
      </span>
      <span className="flex items-center gap-2">
        <span className="font-mono text-sm font-semibold">{mainTableName}</span>
        {isProvisioned && (
          <Badge variant="secondary" className="gap-1">
            <Check className="h-3 w-3" />
            {t('status.PROVISIONED')}
          </Badge>
        )}
      </span>
    </div>
  )
}
