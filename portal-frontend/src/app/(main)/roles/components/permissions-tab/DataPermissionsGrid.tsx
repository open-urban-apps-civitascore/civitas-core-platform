'use client'

import { useTranslations } from 'next-intl'
import { type JSX, useMemo } from 'react'

import { Checkbox } from '@/components/ui/checkbox'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { PermissionItem } from '@/types/permissions'

// Maps row keys to permission name prefixes
const DATA_PERMISSION_ROWS = [
  { key: 'dataset', prefix: 'DATASET' },
  { key: 'datasetPayload', prefix: 'DATASET_PAYLOAD' },
  { key: 'datasetSubscription', prefix: 'DATASET_SUBSCRIPTION' },
  { key: 'datasetDashboard', prefix: 'DATASET_DASHBOARD' },
  { key: 'datasource', prefix: 'DATASOURCE' },
  { key: 'datastructure', prefix: 'DATASTRUCTURE' },
  { key: 'datapool', prefix: 'DATAPOOL' },
] as const

const DATA_PERMISSION_COLUMNS = ['READ', 'CREATE', 'UPDATE', 'DELETE', 'RELEASE', 'MANAGE'] as const

// Only DATASET_SUBSCRIPTION_MANAGE uses the MANAGE column; it belongs to the NGSI-LD API.
const NGSI_LD_ROW_KEYS: readonly string[] = ['datasetSubscription']
const NGSI_LD_COLUMNS: readonly string[] = ['MANAGE']

interface DataPermissionsGridProps {
  permissions: PermissionItem[]
  checkedItems: PermissionItem[]
  setCheckedItems: (items: PermissionItem[]) => void
  isReadOnly: boolean
}

export const DataPermissionsGrid = (props: DataPermissionsGridProps): JSX.Element => {
  const { permissions, checkedItems, setCheckedItems, isReadOnly } = props
  const tRoles = useTranslations('roles.permissionsTab')
  const { isNgsiLdEnabled } = usePlatformFeatures()

  const rows = DATA_PERMISSION_ROWS.filter(row => isNgsiLdEnabled || !NGSI_LD_ROW_KEYS.includes(row.key))
  const columns = DATA_PERMISSION_COLUMNS.filter(col => isNgsiLdEnabled || !NGSI_LD_COLUMNS.includes(col))
  const gridColumns = isNgsiLdEnabled ? 'grid-cols-7' : 'grid-cols-6'

  const permissionMap = useMemo(() => new Map(permissions.map(p => [p.rawName, p])), [permissions])

  const findPermission = (prefix: string, action: string): PermissionItem | undefined =>
    permissionMap.get(`${prefix}_${action}`)

  const isChecked = (permission: PermissionItem | undefined): boolean => {
    if (!permission) return false
    return checkedItems.some(item => item.value === permission.value)
  }

  const onToggle = (permission: PermissionItem | undefined): void => {
    if (!permission || isReadOnly) return
    if (isChecked(permission)) {
      setCheckedItems(checkedItems.filter(item => item.value !== permission.value))
    } else {
      setCheckedItems([...checkedItems, permission])
    }
  }

  // Dashboard rights only open the dashboard; its charts load data through DATASET_PAYLOAD_READ.
  const hasDashboardRight =
    isChecked(findPermission('DATASET_DASHBOARD', 'READ')) || isChecked(findPermission('DATASET_DASHBOARD', 'UPDATE'))
  const shouldShowDashboardPayloadHint = hasDashboardRight && !isChecked(findPermission('DATASET_PAYLOAD', 'READ'))

  return (
    <>
      <div className="border border-[#E5E5E5] rounded-sm overflow-hidden">
        {/* Header row */}
        <div className={`grid ${gridColumns} bg-[#F5F5F5] border-b border-[#E5E5E5]`}>
          <div className="p-3 font-semibold" />
          {columns.map(col => (
            <div key={col} className="p-3 text-center font-semibold text-sm">
              {tRoles(`dataPermissions.${col.toLowerCase() as Lowercase<typeof col>}`)}
            </div>
          ))}
        </div>

        {/* Data rows */}
        {rows.map(row => (
          <div key={row.key} className={`grid ${gridColumns} border-b border-[#E5E5E5] last:border-b-0 bg-white`}>
            <div className="p-3 font-medium text-sm flex items-center">{tRoles(`dataPermissions.${row.key}`)}</div>
            {columns.map(col => {
              const permission = findPermission(row.prefix, col)
              // If no permission exists for this combination (e.g., DATASET_PAYLOAD_RELEASE), show disabled
              return (
                <div key={col} className="p-3 flex items-center justify-center">
                  {permission ? (
                    <Checkbox
                      checked={isChecked(permission)}
                      onClick={() => onToggle(permission)}
                      disabled={isReadOnly}
                      className="w-[16px] h-[16px]"
                    />
                  ) : (
                    <Checkbox disabled checked={false} className="w-[16px] h-[16px] opacity-30" />
                  )}
                </div>
              )
            })}
          </div>
        ))}
      </div>
      {shouldShowDashboardPayloadHint && (
        <p className="mt-2 text-sm text-muted-foreground" data-testid="dashboardWithoutPayloadHint">
          {tRoles('dashboardWithoutPayloadHint')}
        </p>
      )}
    </>
  )
}
