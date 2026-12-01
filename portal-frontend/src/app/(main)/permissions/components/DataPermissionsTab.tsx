'use client'

import { RowSelectionState } from '@tanstack/react-table'
import { useTranslations } from 'next-intl'
import { useMemo, useState } from 'react'

import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { useQueryParams } from '@/hooks/use-query-params'
import { hasMessage } from '@/i18n/messageKeys'
import { Permission, RoleWithPermissions } from '@/types/permissions'

import { PermissionsTable } from './PermissionsTable'

interface DataPermissionsTabProps {
  permissions: Permission[]
  isLoading: boolean
  rowCount: number
}

export const DataPermissionsTab = ({ permissions, isLoading, rowCount }: DataPermissionsTabProps) => {
  const t = useTranslations('permissions')
  const { isNgsiLdEnabled } = usePlatformFeatures()

  const [rowSelection, setRowSelection] = useState<RowSelectionState>({})

  const { setSortingParams, setPaginationParams, pageIndex, pageSize, sorting, totalPages } = useQueryParams()

  const rolesWithPermissions: RoleWithPermissions[] = useMemo(() => {
    const groupedByEntity = new Map<string, Set<string>>()

    for (const permission of permissions) {
      const lastUnderscoreIndex = permission.name.lastIndexOf('_')
      const entityName = permission.name.substring(0, lastUnderscoreIndex)
      // Dataset subscriptions belong to the NGSI-LD API.
      if (entityName === 'DATASET_SUBSCRIPTION' && !isNgsiLdEnabled) {
        continue
      }
      const action = permission.name.substring(lastUnderscoreIndex + 1).toLowerCase()

      if (!groupedByEntity.has(entityName)) {
        groupedByEntity.set(entityName, new Set())
      }
      groupedByEntity.get(entityName)!.add(action)
    }

    return Array.from(groupedByEntity.entries()).map(([name, actions]) => {
      const nameKey = `values.${name}`
      return {
        name: hasMessage(t, nameKey) ? t(nameKey) : name,
        read: actions.has('read'),
        create: actions.has('create'),
        update: actions.has('update'),
        delete: actions.has('delete'),
        release: actions.has('release'),
        manage: actions.has('manage'),
      }
    })
  }, [permissions, t, isNgsiLdEnabled])

  return (
    <PermissionsTable
      permissions={rolesWithPermissions}
      shouldShowPermissionColumns
      isLoading={isLoading}
      rowCount={rowCount}
      pageIndex={pageIndex}
      pageSize={pageSize}
      totalPages={totalPages}
      sorting={sorting}
      rowSelection={rowSelection}
      setRowSelection={setRowSelection}
      onSortingChange={setSortingParams}
      onPaginationChange={setPaginationParams}
    />
  )
}
