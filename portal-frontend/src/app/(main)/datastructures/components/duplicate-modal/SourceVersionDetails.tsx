'use client'

import { useTranslations } from 'next-intl'

import { STATUS_ICONS } from '@/components/status/status-badge/StatusBadge'
import { Badge } from '@/components/ui/badge'
import type { DatastructuresListData } from '@/types/datastructures'

interface SourceVersionDetailsProps {
  version: DatastructuresListData
  isLatest: boolean
}

export const SourceVersionDetails = (props: SourceVersionDetailsProps) => {
  const { version, isLatest } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tStatus = useTranslations('common.status')
  const StatusIcon = version.status ? STATUS_ICONS[version.status] : null

  return (
    <>
      {isLatest && <Badge variant="outline">{t('latest')}</Badge>}
      {version.status && StatusIcon && (
        <span className="flex items-center gap-1.5 text-muted-foreground">
          <StatusIcon className="size-4 text-muted-foreground" aria-hidden />
          {tStatus(version.status)}
        </span>
      )}
    </>
  )
}
