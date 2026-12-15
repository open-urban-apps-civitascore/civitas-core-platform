import { useParams } from 'next/navigation'
import { useCallback, useState } from 'react'

import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { useFocusReturn } from '@/hooks/use-focus-return'

interface StorageModalFromSelectOptions {
  hasStorage: boolean
  isLocked: boolean
}

export const useStorageModalFromSelect = (options: StorageModalFromSelectOptions) => {
  const { hasStorage, isLocked } = options
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canEditDataStorages, canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const [isStorageModalOpen, setIsStorageModalOpen] = useState(false)
  const { returnFocusRef: selectTriggerRef, handleCloseAutoFocus: handleModalCloseAutoFocus } = useFocusReturn()

  const canAddToStorage = hasStorage && canEditDataStorages && canReadDatastructures && !isLocked
  const openStorageModal = useCallback(() => setIsStorageModalOpen(true), [])
  const closeStorageModal = useCallback(() => setIsStorageModalOpen(false), [])

  return {
    datasetId,
    canAddToStorage,
    isStorageModalOpen,
    openStorageModal,
    closeStorageModal,
    selectTriggerRef,
    handleModalCloseAutoFocus,
  }
}
