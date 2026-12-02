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

interface UseDuplicationFlowInput {
  datastructure: Datastructure
  refreshPage: () => void
  activateVersionWhenListed: (versionId: string) => void
}

interface DuplicationRequest {
  // Without a source version the modal starts with the latest version.
  sourceVersionId: string | null
}

export const useDuplicationFlow = (input: UseDuplicationFlowInput) => {
  const { datastructure, refreshPage, activateVersionWhenListed } = input
  const tCommon = useTranslations('common')
  const tVersions = useTranslations('datastructureVersions')
  const router = useRouter()
  const [request, setRequest] = useState<DuplicationRequest | null>(null)

  const requestDuplicate = (sourceVersionId: string | null) => {
    if (sourceVersionId === null && !highestNumberedVersion(datastructure.dataStructureVersions)) return
    setRequest({ sourceVersionId })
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

  const initialSourceVersionId = request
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

  return { requestDuplicate, modalProps }
}
