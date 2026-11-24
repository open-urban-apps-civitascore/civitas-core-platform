import { useTranslations } from 'next-intl'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'

/**
 * The own Data structure version of an API call, read only with the read permission for that Data structure.
 * Without it, the name is the restricted text.
 */
export const useApiCallDataStructureVersion = (
  dataStructureId: string | null,
  versionId: string | null | undefined,
) => {
  const t = useTranslations('datasources.apiCallsTab')
  const { hasScopedPermission } = usePermissions()
  const canRead =
    !!dataStructureId &&
    hasScopedPermission(PERMISSION_NAMES.DATASTRUCTURE_READ, ASSIGNMENT_SCOPE_TYPES.DATASTRUCTURE, dataStructureId)
  const { data } = useGetDatastructureVersion({
    datastructureId: dataStructureId ?? '',
    versionId: versionId ?? '',
    isEnabled: !!versionId && canRead,
  })
  const version = data?.data
  return {
    version,
    name: canRead ? version?.dataStructure.name : t('dataStructure.restricted'),
  }
}
