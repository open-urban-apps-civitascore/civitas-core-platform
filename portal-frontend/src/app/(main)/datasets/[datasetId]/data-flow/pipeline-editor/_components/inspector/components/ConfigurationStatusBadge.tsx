'use client'

import { useTranslations } from 'next-intl'

import { Badge } from '@/components/ui/badge'

export const ConfigurationStatusBadge = ({ isConfigured }: { isConfigured: boolean }) => {
  const t = useTranslations('pipelineEditor.inspector')
  return (
    <Badge variant="secondary" className="shrink-0">
      {isConfigured ? t('configured') : t('notConfigured')}
    </Badge>
  )
}
