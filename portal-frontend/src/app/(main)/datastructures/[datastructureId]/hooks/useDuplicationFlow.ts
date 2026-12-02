'use client'

import { useRouter } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useState } from 'react'
import { toast } from 'sonner'

import type { Datastructure, DatastructureVersion } from '@/types/datastructures'
import {
  getDatastructureVersionHref,
  highestNumberedVersion,
  mapDatastructureApiToListData,
} from '@/utils/datastructures'

import type { DuplicateModalProps } from '../../components/duplicate-modal/DuplicateModal'
import type { SaveBeforeDuplicateModalProps } from '../../components/duplicate-modal/SaveBeforeDuplicateModal'

type AfterSave = (isSaved: boolean, hasSentRequest: boolean) => void

interface UseDuplicationFlowInput {
  datastructure: Datastructure
  refreshPage: () => void
  activateVersionWhenListed: (versionId: string) => void
  hasUnsavedChanges: boolean
  saveAll: (afterSave: AfterSave) => Promise<boolean>
  savedIdOf: (versionId: string) => string
  isSaving: boolean
  isRefreshing: boolean
}

interface DuplicationRequest {
  // Without a source version the modal starts with the latest version.
  sourceVersionId: string | null
}

export const useDuplicationFlow = (input: UseDuplicationFlowInput) => {
  const {
    datastructure,
    refreshPage,
    activateVersionWhenListed,
    hasUnsavedChanges,
    saveAll,
    savedIdOf,
    isSaving,
    isRefreshing,
  } = input
  const tCommon = useTranslations('common')
  const tVersions = useTranslations('datastructureVersions')
  const router = useRouter()
  const [request, setRequest] = useState<DuplicationRequest | null>(null)
  const [requestToSaveFirst, setRequestToSaveFirst] = useState<DuplicationRequest | null>(null)

  const requestDuplicate = (sourceVersionId: string | null) => {
    if (sourceVersionId === null && !highestNumberedVersion(datastructure.dataStructureVersions)) return
    if (hasUnsavedChanges) setRequestToSaveFirst({ sourceVersionId })
    else setRequest({ sourceVersionId })
  }

  // The question also closes when nothing was saved.
  const saveAndDuplicate = async () => {
    if (!requestToSaveFirst) return
    const { sourceVersionId } = requestToSaveFirst
    await saveAll((isSaved, hasSentRequest) => {
      if (isSaved) setRequest({ sourceVersionId: sourceVersionId && savedIdOf(sourceVersionId) })
      if (isSaved || hasSentRequest) refreshPage()
    })
    setRequestToSaveFirst(null)
  }

  const handleVersionCreated = (version: DatastructureVersion) => {
    toast.success(tVersions('messages.duplicateSuccess'))
    refreshPage()
    activateVersionWhenListed(version.id)
  }

  const handleDatastructureCreated = (newDatastructure: Datastructure) => {
    toast.success(tCommon('messages.createSuccess', { item: tCommon('items.datastructure') }))
    router.push(getDatastructureVersionHref(newDatastructure.id, newDatastructure.dataStructureVersions[0].id))
  }

  // The modal waits until the refresh has finished.
  const initialSourceVersionId =
    request && !isRefreshing
      ? (request.sourceVersionId ?? highestNumberedVersion(datastructure.dataStructureVersions)?.id ?? null)
      : null

  const modalProps: DuplicateModalProps | null = initialSourceVersionId
    ? {
        datastructure: mapDatastructureApiToListData(datastructure),
        initialSourceVersionId,
        onClose: () => setRequest(null),
        onVersionCreated: handleVersionCreated,
        onDatastructureCreated: handleDatastructureCreated,
      }
    : null

  const saveFirstProps: SaveBeforeDuplicateModalProps = {
    isOpen: requestToSaveFirst !== null,
    isSaving,
    onCancel: () => setRequestToSaveFirst(null),
    onConfirm: () => void saveAndDuplicate(),
  }

  return { requestDuplicate, modalProps, saveFirstProps }
}
