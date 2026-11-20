'use client'

import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES, type PermissionName } from '@/types/currentUser'
import type { Datastructure } from '@/types/datastructures'

export interface DatastructurePermissions {
  canEdit: boolean
  canRelease: boolean
  canDelete: boolean
}

export const useDatastructurePermissions = (datastructure: Pick<Datastructure, 'id'>): DatastructurePermissions => {
  const { hasScopedPermission } = usePermissions()

  const scoped = (permission: PermissionName) =>
    hasScopedPermission(permission, ASSIGNMENT_SCOPE_TYPES.DATASTRUCTURE, datastructure.id)

  return {
    canEdit: scoped(PERMISSION_NAMES.DATASTRUCTURE_UPDATE),
    canRelease: scoped(PERMISSION_NAMES.DATASTRUCTURE_RELEASE),
    canDelete: scoped(PERMISSION_NAMES.DATASTRUCTURE_DELETE),
  }
}
