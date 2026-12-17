'use client'

import { useQueryClient } from '@tanstack/react-query'
import { MoreVertical } from 'lucide-react'
import { useRouter } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { type RefObject, useRef, useState } from 'react'
import { toast } from 'sonner'

import { DATASETS_QUERY_KEY } from '@/app/services/api/datasets/clientRequests'
import { DATASINKS_QUERY_KEY, useDeleteDataSink } from '@/app/services/api/datasets/datasinks/clientRequests'
import { LAYERS_QUERY_KEY } from '@/app/services/api/datasets/layers/clientRequests'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { useConfirmation } from '@/hooks/use-confirmation'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { useFocusReturn } from '@/hooks/use-focus-return'
import type { DataSink } from '@/types/datasinks'
import { holdsProvisionedData, isUsedByPipeline } from '@/utils/dataStorages'
import {
  isDataSinkLinkedByPipelineError,
  isNotDraftError,
  isNotFoundError,
  isRemovalNotConfirmedError,
  isResourceInUseError,
  isSagaInFlightError,
} from '@/utils/errors'

import { DataStorageModal } from '../../components/data-storage/DataStorageModal'

interface DataStorageMenuProps {
  datasetId: string
  dataSink: DataSink
  fallbackFocusRef?: RefObject<HTMLElement | null>
}

export const DataStorageMenu = (props: DataStorageMenuProps) => {
  const { datasetId, dataSink, fallbackFocusRef } = props
  const t = useTranslations('dataStorages')
  const tPipelineHeader = useTranslations('pipelineEditor.header')
  const router = useRouter()
  const queryClient = useQueryClient()
  const deleteDataSink = useDeleteDataSink()
  const { confirm, dialog } = useConfirmation()
  const [isEditOpen, setIsEditOpen] = useState(false)
  const { returnFocusRef, handleCloseAutoFocus } = useFocusReturn()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const hasStoredData = holdsProvisionedData(dataSink)
  const isDeletedRef = useRef(false)

  const restoreFocus = () => {
    if (isDeletedRef.current) fallbackFocusRef?.current?.focus()
    else returnFocusRef.current?.focus()
  }

  const handleConfirmCloseAutoFocus = (event: Event) => {
    event.preventDefault()
    restoreFocus()
  }

  const reloadStorages = () => {
    queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, datasetId] })
    router.refresh()
  }

  const showDeleteError = (error: unknown) => {
    if (isDataSinkLinkedByPipelineError(error)) {
      reloadStorages()
      toast.error(t('messages.deleteInUse'))
    } else if (isResourceInUseError(error) || isNotFoundError(error) || isRemovalNotConfirmedError(error)) {
      reloadStorages()
      toast.error(t('messages.deleteChanged'))
    } else if (isNotDraftError(error)) {
      toast.error(tPipelineHeader('notDraftError'))
    } else if (isSagaInFlightError(error)) {
      toast.error(tPipelineHeader('sagaInFlightError'))
    } else {
      toast.error(t('messages.deleteError'))
    }
  }

  const handleDelete = async () => {
    if (!(await confirm())) return
    try {
      await deleteDataSink.mutateAsync({ datasetId, dataSinkId: dataSink.id, isDataLossConfirmed: hasStoredData })
    } catch (error) {
      showDeleteError(error)
      return
    }
    queryClient.invalidateQueries({ queryKey: [DATASETS_QUERY_KEY] })
    queryClient.invalidateQueries({ queryKey: [LAYERS_QUERY_KEY] })
    router.refresh()
    toast.success(t(hasStoredData ? 'messages.scheduledSuccess' : 'messages.deleteSuccess'))
    if (hasStoredData) return
    isDeletedRef.current = true
    restoreFocus()
  }

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button
            ref={returnFocusRef}
            variant="ghost"
            size="icon"
            className="h-8 w-8"
            aria-label={t('actions.menuLabel', { name: dataSink.name })}
          >
            <MoreVertical className="h-4 w-4" />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end">
          <DropdownMenuItem disabled={deleteDataSink.isPending} onSelect={() => setIsEditOpen(true)}>
            {t('actions.edit')}
          </DropdownMenuItem>
          <DropdownMenuItem
            variant="destructive"
            disabled={isUsedByPipeline(dataSink) || deleteDataSink.isPending}
            onSelect={handleDelete}
          >
            {t('actions.delete')}
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      {isEditOpen && (
        <DataStorageModal
          datasetId={datasetId}
          dataSinkType={dataSink.dataSinkType}
          dataSink={dataSink}
          canPickDataStructures={canReadDatastructures}
          onClose={() => setIsEditOpen(false)}
          onCloseAutoFocus={handleCloseAutoFocus}
        />
      )}
      <WarningModal
        open={dialog.open}
        onOpenChange={isOpen => !isOpen && dialog.onCancel()}
        title={t('deleteConfirm.title')}
        description={t(hasStoredData ? 'deleteConfirm.provisioned' : 'deleteConfirm.notProvisioned', {
          name: dataSink.name,
        })}
        confirmButtonTitle={t('deleteConfirm.confirm')}
        onDiscard={dialog.onCancel}
        onConfirm={dialog.onConfirm}
        onCloseAutoFocus={handleConfirmCloseAutoFocus}
      />
    </>
  )
}
