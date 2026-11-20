'use client'

import { useRouter } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useState } from 'react'
import { toast } from 'sonner'

import { useDeleteDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { isResourceInUseError } from '@/utils/errors'

interface VersionToDelete {
  datastructureId: string
  versionId: string
  deleteLocally?: () => void
}

interface DeletionRequest extends VersionToDelete {
  inUse: boolean
}

interface UseDatastructureVersionActionsInput {
  refresh?: () => void
}

export const useDatastructureVersionActions = (input: UseDatastructureVersionActionsInput = {}) => {
  const tCommon = useTranslations('common')
  const tVersions = useTranslations('datastructureVersions')
  const router = useRouter()
  const deleteVersionMutation = useDeleteDatastructureVersion()
  const [versionToDelete, setVersionToDelete] = useState<VersionToDelete | null>(null)
  const [isInUseInfoOpen, setIsInUseInfoOpen] = useState(false)
  const refresh = input.refresh ?? (() => router.refresh())

  const requestDeletion = (request: DeletionRequest) => {
    const { inUse: isInUse, ...version } = request
    if (isInUse) setIsInUseInfoOpen(true)
    else setVersionToDelete(version)
  }

  const deleteVersion = () => {
    if (!versionToDelete) return
    const { datastructureId, versionId, deleteLocally } = versionToDelete
    if (deleteLocally) {
      deleteLocally()
      setVersionToDelete(null)
      return
    }
    deleteVersionMutation.mutate(
      { data: undefined, endpoint: `/datastructures/${datastructureId}/versions/${versionId}` },
      {
        onSuccess: () => {
          toast.success(tCommon('success.deletionSuccess', { item: tCommon('items.datastructureVersion') }))
          refresh()
        },
        onError: error => {
          if (isResourceInUseError(error)) setIsInUseInfoOpen(true)
          else toast.error(tVersions('errors.deletionError'))
        },
        onSettled: () => setVersionToDelete(null),
      },
    )
  }

  return {
    versionToDelete,
    isInUseInfoOpen,
    isDeleting: deleteVersionMutation.isPending,
    requestDeletion,
    deleteVersion,
    cancelDeletion: () => setVersionToDelete(null),
    closeInUseInfo: () => setIsInUseInfoOpen(false),
  }
}

export type DatastructureVersionActions = ReturnType<typeof useDatastructureVersionActions>
