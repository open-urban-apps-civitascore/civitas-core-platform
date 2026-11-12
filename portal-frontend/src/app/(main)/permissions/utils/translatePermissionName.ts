import type { useTranslations } from 'next-intl'

import { hasMessage } from '@/i18n/messageKeys'

export const translatePermissionName = (item: string, t: ReturnType<typeof useTranslations<never>>): string => {
  const lastUnderscoreIndex = item.lastIndexOf('_')
  if (lastUnderscoreIndex === -1) return item

  const permission = item.substring(0, lastUnderscoreIndex)
  const action = item.substring(lastUnderscoreIndex + 1).toLowerCase()

  const permissionKey = `permissions.values.${permission}`
  const actionKey = `permissions.actions.${action}`

  if (!hasMessage(t, permissionKey) || !hasMessage(t, actionKey)) {
    return item
  }

  return t('permissions.systemPermissions.entry', {
    permission: t(permissionKey),
    action: t(actionKey),
  })
}
