import { useParams } from 'next/navigation'
import { useCallback, useRef, useState } from 'react'

import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'

interface StorageModalFromSelectOptions {
  hasStorage: boolean
  isLocked: boolean
}

export const useStorageModalFromSelect = (options: StorageModalFromSelectOptions) => {
  const { hasStorage, isLocked } = options
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canEditDataStorages, canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const [isStorageModalOpen, setIsStorageModalOpen] = useState(false)
  const selectTriggerRef = useRef<HTMLButtonElement>(null)

  const canAddToStorage = hasStorage && canEditDataStorages && canReadDatastructures && !isLocked
  const openStorageModal = useCallback(() => setIsStorageModalOpen(true), [])
  const closeStorageModal = useCallback(() => setIsStorageModalOpen(false), [])

  // The modal opens from a list item that is gone once it closes.
  const handleModalCloseAutoFocus = useCallback((event: Event) => {
    event.preventDefault()
    selectTriggerRef.current?.focus()
  }, [])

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
