'use client'

import { useTranslations } from 'next-intl'

interface ApiAccessBadge {
  label: string
  tooltip?: string
}

export const useApiAccessBadge = (isOpenDataAccess: boolean): ApiAccessBadge => {
  const t = useTranslations('datasets.overview.completion.apis.config')

  if (isOpenDataAccess) {
    return { label: t('openDataBadge') }
  }
  return { label: t('protectedBadge'), tooltip: t('protectedBadgeTooltip') }
}
