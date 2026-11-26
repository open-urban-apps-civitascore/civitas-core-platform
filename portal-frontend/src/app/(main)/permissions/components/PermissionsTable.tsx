import { CellContext, ColumnDef, createColumnHelper, getCoreRowModel, useReactTable } from '@tanstack/react-table'
import { Check } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { DataTable } from '@/components/table/DataTable'
import { SortableTableHeader } from '@/components/table/sortable-table-header/SortableTableHeader'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { RoleWithPermissions } from '@/types/permissions'
import { TableProps } from '@/types/table'
import { resolveUpdater } from '@/utils/table'

interface PermissionsTableProps extends TableProps<RoleWithPermissions> {
  permissions: RoleWithPermissions[]
  shouldShowPermissionColumns?: boolean
}

export const PermissionsTable = (props: PermissionsTableProps) => {
  const {
    permissions,
    isLoading,
    sorting,
    pageIndex,
    pageSize,
    totalPages,
    rowSelection,
    rowCount,
    onPaginationChange,
    onSortingChange,
    shouldShowPermissionColumns = false,
  } = props

  const t = useTranslations('permissions')
  const { isNgsiLdEnabled } = usePlatformFeatures()

  const columnHelper = createColumnHelper<RoleWithPermissions>()

  const baseColumns = [
    columnHelper.accessor('name', {
      header: ({ column }) => {
        return <SortableTableHeader column={column} title={t('tableHeaders.name')} />
      },
      cell: info => info.getValue(),
      meta: {
        truncate: true,
        style: {
          width: shouldShowPermissionColumns ? '40%' : '100%',
        },
      },
    }),
  ]

  const permissionCellFunction = (info: CellContext<RoleWithPermissions, boolean>) => {
    const isGranted = info.getValue()
    const columnName = info.column.columnDef.header as string
    const label = `${columnName}: ${isGranted ? t('accessible.granted') : t('accessible.notGranted')}`

    return (
      <span role="img" aria-label={label}>
        {isGranted && <Check className="h-4 w-4" />}
      </span>
    )
  }
  const permissionColumns: ColumnDef<RoleWithPermissions, boolean>[] = [
    columnHelper.accessor('read', {
      header: t('actions.read'),
      cell: permissionCellFunction,
    }),
    columnHelper.accessor('create', {
      header: t('actions.create'),
      cell: permissionCellFunction,
    }),
    columnHelper.accessor('update', {
      header: t('actions.update'),
      cell: permissionCellFunction,
    }),
    columnHelper.accessor('delete', {
      header: t('actions.delete'),
      cell: permissionCellFunction,
    }),
    columnHelper.accessor('release', {
      header: t('actions.release'),
      cell: permissionCellFunction,
    }),
    // Only DATASET_SUBSCRIPTION_MANAGE uses Manage; it belongs to the NGSI-LD API.
    ...(isNgsiLdEnabled
      ? [
          columnHelper.accessor('manage', {
            header: t('actions.manage'),
            cell: permissionCellFunction,
          }),
        ]
      : []),
  ]

  const getColumns = () => {
    return shouldShowPermissionColumns ? [...baseColumns, ...permissionColumns] : baseColumns
  }

  const table = useReactTable({
    columns: getColumns(),
    data: permissions,
    getCoreRowModel: getCoreRowModel(),
    rowCount,
    manualPagination: true,
    manualSorting: true,
    state: { pagination: { pageIndex, pageSize }, sorting, rowSelection },
    onPaginationChange: updater => {
      onPaginationChange(resolveUpdater(updater, { pageIndex, pageSize }))
    },
    onSortingChange: updater => onSortingChange(resolveUpdater(updater, sorting)),
  })

  return (
    <DataTable
      table={table}
      pageIndex={pageIndex}
      pageSize={pageSize}
      totalPages={totalPages}
      isLoading={isLoading}
      isPaginationHidden={true}
    />
  )
}
