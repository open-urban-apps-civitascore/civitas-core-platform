import { DialogProps } from '@radix-ui/react-dialog'
import {
  CellContext,
  createColumnHelper,
  getCoreRowModel,
  getExpandedRowModel,
  getSortedRowModel,
  PaginationState,
  RowSelectionState,
  SortingState,
  useReactTable,
} from '@tanstack/react-table'
import { ArrowLeft } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useEffect, useState } from 'react'

import { useGetDatastructures } from '@/app/services/api/datastructures/clientRequests'
import { ActionButtons } from '@/components/action-buttons/ActionButtons'
import { DatastructureTypeBadge } from '@/components/datastructure-type-badge/DatastructureTypeBadge'
import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { SearchHeader } from '@/components/search-area/SearchArea'
import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { VersionStatusCounts } from '@/components/status/version-status-counts/VersionStatusCounts'
import { DataTable } from '@/components/table/DataTable'
import { ExpanderCell } from '@/components/table/expander-cell/ExpanderCell'
import { SortableTableHeader } from '@/components/table/sortable-table-header/SortableTableHeader'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useQueryParams } from '@/hooks/use-query-params'
import { DatastructuresListData } from '@/types/datastructures'
import { mapDatastructuresApiToListData } from '@/utils/datastructures'
import { isPageIndexHigherThanTotalPages, resolveUpdater } from '@/utils/table'

export interface SelectedDatastructureVersion {
  /** The registry's pin of the version's model, the URN a reference to it carries. */
  modelUrn: string
}

interface DataModelImportModalProps extends DialogProps {
  selectedVersion: string | null
  datasourceTitle: string
  onSelectVersion: (selection: RowSelectionState, selectedVersion?: SelectedDatastructureVersion) => void
  isUpdating?: boolean
  // If true, the import button is enabled when a saved datastructure gets unselected
  canRemoveSelection?: boolean
  // Texts for a caller that picks a version instead of importing a model.
  title?: string
  confirmButtonTitle?: string
  /** Shows a back arrow before the title that closes the modal. */
  isBackShown?: boolean
}

export const DataModelImportModal = (props: DataModelImportModalProps) => {
  const {
    selectedVersion,
    datasourceTitle,
    open,
    onOpenChange = () => {},
    onSelectVersion,
    isUpdating = false,
    canRemoveSelection = true,
    title,
    confirmButtonTitle,
    isBackShown = false,
  } = props
  const t = useTranslations('datasources.dataModel.importModal')
  const tCommon = useTranslations('common')
  const tDatastructures = useTranslations('datastructures')
  const [pageIndex, setPageIndex] = useState(0)
  const [pageSize, setPageSize] = useState(10)
  const [sorting, setSorting] = useState<SortingState>([])
  const [searchString, setSearchString] = useState('')
  const [selection, setSelection] = useState<RowSelectionState>({})
  const { getApiRequestParams } = useQueryParams()

  useEffect(() => {
    setSelection(open && selectedVersion ? { [selectedVersion]: true } : {})
  }, [open, selectedVersion])

  const apiParams = getApiRequestParams({ pageIndex, pageSize, sorting, search: searchString })

  const { data: datastructuresData, isFetching: isFetchingDatasources } = useGetDatastructures({
    params: apiParams,
  })

  const selectableDatastructures = (datastructuresData?.data || []).map(datastructure => ({
    ...datastructure,
    dataStructureVersions: datastructure.dataStructureVersions.filter(version => version.version !== null),
  }))

  const datastructures = mapDatastructuresApiToListData(selectableDatastructures)

  const findSelectedVersion = (rowId: string | undefined): SelectedDatastructureVersion | undefined => {
    for (const datastructure of datastructures) {
      const version = datastructure.versions.find(item => `${datastructure.id}/${item.id}` === rowId)
      if (version?.modelUrn) {
        return { modelUrn: version.modelUrn }
      }
    }
    return undefined
  }

  const handleConfirm = () => {
    onSelectVersion(selection, findSelectedVersion(Object.keys(selection)[0]))
  }

  const rowCount = datastructuresData?.totalElements || 0
  const totalPages = Math.ceil(rowCount / pageSize)

  useEffect(() => {
    if (isPageIndexHigherThanTotalPages(pageIndex, totalPages)) {
      setPageIndex(totalPages - 1)
    }
  }, [pageIndex, totalPages])

  const handlePagination = (newPagination: PaginationState) => {
    setPageIndex(newPagination.pageIndex)
    setPageSize(newPagination.pageSize)
  }

  // for accessibility: avoid losing focus after toggeling checkboxes via keyboard
  const setFocus = (elementId: string) => {
    requestAnimationFrame(() => {
      const element = document.getElementById(elementId)
      element?.focus()
    })
  }

  const columnHelper = createColumnHelper<DatastructuresListData>()

  const columns = [
    columnHelper.accessor('id', {
      header: 'id',
      cell: info => info.getValue(),
      enableHiding: true,
    }),
    columnHelper.accessor('name', {
      header: ({ column }) => <SortableTableHeader column={column} title={tDatastructures('tableHeaders.name')} />,
      cell: ({ row }: CellContext<DatastructuresListData, unknown>) =>
        row.depth > 0 ? (
          <div className="flex items-center pl-6 gap-3 font-medium">
            <Checkbox
              checked={row.getIsSelected()}
              onCheckedChange={value => {
                row.toggleSelected(!!value)
                setFocus(row.id)
              }}
              aria-label={`Select datastructure ${row.original.name}`}
              id={row.id}
            />
            <span>{row.original.name}</span>
          </div>
        ) : (
          <ExpanderCell row={row} className="font-medium">
            <span className="flex items-center gap-2">
              <span className="truncate">{row.original.name}</span>
              {row.original.type && <DatastructureTypeBadge type={row.original.type} />}
            </span>
          </ExpanderCell>
        ),
      meta: {
        style: {
          minWidth: '200px',
          color: 'var(--foreground)',
          fontWeight: '500',
        },
      },
    }),
    columnHelper.accessor('description', {
      header: tDatastructures('tableHeaders.description'),
      cell: info => info.getValue(),
      meta: {
        style: {
          minWidth: '200px',
        },
      },
    }),
    columnHelper.accessor('origin', {
      header: tDatastructures('tableHeaders.origin'),
      cell: info => info.getValue() ?? '-',
      meta: {
        style: {
          width: '10%',
          minWidth: '100px',
        },
      },
    }),
    columnHelper.accessor('versionNumber', {
      header: tDatastructures('tableHeaders.versionNumber'),
      cell: info => info.getValue() || '-',
      meta: {
        style: {
          minWidth: '100px',
        },
      },
    }),
    columnHelper.accessor('status', {
      header: tDatastructures('tableHeaders.status'),
      cell: ({ row }: CellContext<DatastructuresListData, unknown>) => {
        if (row.depth === 0) {
          return <VersionStatusCounts versionCountByStatus={row.original.versionCountByStatus} />
        }
        const { status } = row.original
        return status ? <StatusBadge status={status} /> : '-'
      },
      meta: {
        style: {
          minWidth: '120px',
        },
      },
    }),
  ]

  const table = useReactTable({
    getRowId: (row, _, parent) => (!parent ? row.id : `${parent.id}/${row.id}`),
    columns: columns,
    data: datastructures,
    rowCount,
    state: {
      pagination: { pageIndex, pageSize },
      sorting,
      rowSelection: selection,
    },
    initialState: {
      columnVisibility: {
        id: false,
      },
    },
    manualPagination: true,
    manualSorting: true,
    getSubRows: row => row.versions || [],
    getExpandedRowModel: getExpandedRowModel(),
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
    onPaginationChange: updater => {
      handlePagination(resolveUpdater(updater, { pageIndex, pageSize }))
    },
    onRowSelectionChange: updater => {
      const next = resolveUpdater(updater, selection)
      const selectedIds = Object.entries(next)
        .filter(([, isSelected]) => isSelected)
        .map(([id]) => id)
      if (selectedIds.length === 0) {
        setSelection({})
        return
      }
      const lastSelectedId = selectedIds[selectedIds.length - 1]
      setSelection({ [lastSelectedId]: true })
    },
    onSortingChange: updater => setSorting(resolveUpdater(updater, sorting)),
  })

  // Import button disabled when loading, no datastructure selected or current selection is equal to saved selection
  // When canRemoveSelection is true and a saved datastructure gets unselected, the import button is enabled (datastructure is removed)
  const isImportButtonDisabled =
    isUpdating ||
    isFetchingDatasources ||
    Object.keys(selection)[0] === selectedVersion ||
    (JSON.stringify(selection) === '{}' && !selectedVersion) ||
    (JSON.stringify(selection) === '{}' && !canRemoveSelection)

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent
        data-testid="dataModelImportModal"
        className="block sm:max-w-[95%] sm:w-[95%] md:max-w-[1061px] h-[80%] max-h-[743px]  [--title-height:64px] [--button-height:60px]"
      >
        <DialogHeader>
          <div className="flex items-center gap-3">
            {isBackShown && (
              <Button
                type="button"
                variant="outline"
                size="icon"
                className="h-8 w-8"
                aria-label={tCommon('actions.back')}
                onClick={() => onOpenChange(false)}
              >
                <ArrowLeft className="h-4 w-4" />
              </Button>
            )}
            <DialogTitle>{title ?? t('title')}</DialogTitle>
          </div>
          <DialogDescription>{t('to', { name: datasourceTitle })}</DialogDescription>
        </DialogHeader>
        <SearchHeader
          searchString={searchString}
          onChangeSearchString={newSearchString => setSearchString(newSearchString)}
          className="my-2"
        />
        <div className="h-[calc(100%-var(--search-height)-var(--title-height)-var(--button-height))]">
          {isUpdating ? (
            <LoadingSpinner className="h-full" />
          ) : (
            <DataTable
              table={table}
              pageIndex={pageIndex}
              pageSize={pageSize}
              totalPages={totalPages}
              isLoading={isFetchingDatasources}
            />
          )}
        </div>
        <ActionButtons
          confirmButtonType="button"
          onConfirmClick={handleConfirm}
          onCancelClick={() => onOpenChange(false)}
          isConfirmButtonDisabled={isImportButtonDisabled}
          hasCard={false}
          confirmButtonTitle={confirmButtonTitle ?? tCommon('actions.import')}
        />
      </DialogContent>
    </Dialog>
  )
}
