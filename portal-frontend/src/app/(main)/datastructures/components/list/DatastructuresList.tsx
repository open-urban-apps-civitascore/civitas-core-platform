'use client'

import { Plus } from 'lucide-react'
import { useRouter } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useEffect, useState } from 'react'
import { toast } from 'sonner'

import { useDeleteDatastructure } from '@/app/services/api/datastructures/clientRequests'
import { InfoModal } from '@/components/modals/info-modal/InfoModal'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { PageBackground } from '@/components/page-background/PageBackground'
import { PageContainer } from '@/components/page-container/PageContainer'
import { PageHeader } from '@/components/page-header/PageHeader'
import { SearchHeader } from '@/components/search-area/SearchArea'
import { TableContainer } from '@/components/table-container/TableContainer'
import { Button } from '@/components/ui/button'
import { usePermissions } from '@/hooks/use-permissions'
import { useQueryParams } from '@/hooks/use-query-params'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructuresListData } from '@/types/datastructures'
import { isResourceInUseError } from '@/utils/errors'

import { useDatastructureVersionActions } from '../../hooks/useDatastructureVersionActions'
import { DuplicateModal } from '../duplicate-modal/DuplicateModal'
import { DatastructuresTable } from './DatastructuresTable'

interface DuplicateTarget {
  datastructureId: string
  versionId: string
}

interface DatastructuresListProps {
  datastructures: DatastructuresListData[]
  rowCount: number
}

export const DatastructuresList = (props: DatastructuresListProps) => {
  const { datastructures, rowCount } = props
  const t = useTranslations('datastructures')
  const tVersion = useTranslations('datastructureVersions')
  const tCommon = useTranslations('common')
  const router = useRouter()
  const [datastructureToDelete, setDatastructureToDelete] = useState<string | null>(null)
  const [isDeletionInfoModalOpen, setIsDeletionInfoModalOpen] = useState(false)
  const [isDeletionWarningModalOpen, setIsDeletionWarningModalOpen] = useState(false)
  const deleteDatastructure = useDeleteDatastructure()
  const [duplicateTarget, setDuplicateTarget] = useState<DuplicateTarget | null>(null)
  const versionActions = useDatastructureVersionActions()
  const isLoading = deleteDatastructure.isPending
  const { hasPermissionInScope } = usePermissions()
  const {
    pageIndex,
    pageSize,
    search,
    sorting,
    totalPages,
    setPaginationParams,
    setSearchParam,
    setSortingParams,
    setTotalPages,
  } = useQueryParams()

  useEffect(() => setTotalPages(Math.ceil(rowCount / pageSize) || 1), [rowCount, pageSize, setTotalPages])

  const handleDeleteDatastructure = () => {
    if (datastructureToDelete) {
      deleteDatastructure.mutate(datastructureToDelete, {
        onSuccess: () => {
          toast.success(tCommon('success.deletionSuccess', { item: tCommon('items.datastructure') }))
          router.refresh()
        },
        onError: error => {
          toast.error(isResourceInUseError(error) ? t('errors.inUseError') : t('errors.deletionError'))
        },
        onSettled: () => {
          setIsDeletionWarningModalOpen(false)
          setDatastructureToDelete(null)
        },
      })
    }
  }

  const handleDeleteDatastructureClick = (id: string) => {
    const datastructure = datastructures.find(datastructure => datastructure.id === id)
    if (!datastructure) return
    if (datastructure.inUse) setIsDeletionInfoModalOpen(true)
    else {
      setDatastructureToDelete(id)
      setIsDeletionWarningModalOpen(true)
    }
  }

  const handleDeleteVersionClick = (datastructureId: string, versionId: string) => {
    const datastructure = datastructures.find(datastructure => datastructure.id === datastructureId)
    const version = datastructure?.versions.find(version => version.id === versionId)
    if (!version) return
    versionActions.requestDeletion({ datastructureId, versionId, inUse: version.inUse ?? false })
  }

  const handleDuplicateVersionClick = (datastructureId: string, versionId: string) => {
    setDuplicateTarget({ datastructureId, versionId })
  }

  const handleVersionCreated = () => {
    toast.success(tVersion('messages.duplicateSuccess'))
    router.refresh()
  }

  const handleDatastructureCreated = () => {
    toast.success(tCommon('messages.createSuccess', { item: tCommon('items.datastructure') }))
    router.refresh()
  }

  const datastructureToDuplicate = datastructures.find(
    datastructure => datastructure.id === duplicateTarget?.datastructureId,
  )

  const handleDiscardDeletion = () => {
    setDatastructureToDelete(null)
    setIsDeletionWarningModalOpen(false)
  }

  const CustomElement = hasPermissionInScope(PERMISSION_NAMES.DATASTRUCTURE_CREATE, ASSIGNMENT_SCOPE_TYPES.TENANT) ? (
    <Button data-testid="addDatastructureButton" onClick={() => router.push('datastructures/create')}>
      <Plus />
      {t('newDatasource')}
    </Button>
  ) : undefined

  return (
    <PageContainer headerType="withSubTabsOrSubtitle" testId="datastructuresPage">
      <PageHeader title={t('title')} subtitle={t('subtitle')} />
      <PageBackground>
        <TableContainer>
          <SearchHeader customElement={CustomElement} onChangeSearchString={setSearchParam} searchString={search} />
          <DatastructuresTable
            datastructures={datastructures}
            rowCount={rowCount}
            pageIndex={pageIndex}
            pageSize={pageSize}
            sorting={sorting}
            totalPages={totalPages}
            onPaginationChange={setPaginationParams}
            onSortingChange={setSortingParams}
            onDeleteDatastructureClick={handleDeleteDatastructureClick}
            onDeleteVersionClick={handleDeleteVersionClick}
            onDuplicateVersionClick={handleDuplicateVersionClick}
          />
        </TableContainer>
      </PageBackground>
      <InfoModal
        open={isDeletionInfoModalOpen}
        title={t('infoModal.title')}
        description={t('infoModal.description')}
        onClose={() => setIsDeletionInfoModalOpen(false)}
      />
      <WarningModal
        open={isDeletionWarningModalOpen}
        title={tCommon('deletionWarningModal.title', { item: tCommon('items.datastructure') })}
        description={tCommon('deletionWarningModal.description')}
        onDiscard={handleDiscardDeletion}
        confirmButtonTitle={tCommon('actions.delete')}
        onConfirm={handleDeleteDatastructure}
        isLoading={isLoading}
      />
      <InfoModal
        open={versionActions.isInUseInfoOpen}
        title={tVersion('infoModal.title')}
        description={tVersion('infoModal.description')}
        onClose={versionActions.closeInUseInfo}
      />
      <WarningModal
        open={!!versionActions.versionToDelete}
        title={tVersion('deleteConfirm.title')}
        description={tVersion('deleteConfirm.description')}
        onDiscard={versionActions.cancelDeletion}
        confirmButtonTitle={tCommon('actions.delete')}
        onConfirm={versionActions.deleteVersion}
        isLoading={versionActions.isDeleting}
      />
      {duplicateTarget && datastructureToDuplicate && (
        <DuplicateModal
          datastructure={datastructureToDuplicate}
          initialSourceVersionId={duplicateTarget.versionId}
          onClose={() => setDuplicateTarget(null)}
          onVersionCreated={handleVersionCreated}
          onDatastructureCreated={handleDatastructureCreated}
        />
      )}
    </PageContainer>
  )
}
