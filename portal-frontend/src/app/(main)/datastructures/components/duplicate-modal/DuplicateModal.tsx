'use client'

import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { useDuplicateDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import {
  DatastructuresListData,
  DatastructureVersion,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { duplicationErrorMessage, nextVersionNumber } from '@/utils/datastructures'

import { VersionJumpSelector } from '../version-jump/VersionJumpSelector'

interface DuplicateModalProps {
  datastructure: DatastructuresListData
  initialSourceVersionId: string
  onClose: () => void
  onVersionCreated: (version: DatastructureVersion) => void
}

export const DuplicateModal = (props: DuplicateModalProps) => {
  const { datastructure, initialSourceVersionId, onClose, onVersionCreated } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tVersionSelection = useTranslations('datastructureEditor.versionSelection')
  const tVersions = useTranslations('datastructureVersions')
  const tActions = useTranslations('common.actions')
  const duplicateVersion = useDuplicateDatastructureVersion()
  const [versionIncrement, setVersionIncrement] = useState<VersionIncrement>(VERSION_INCREMENTS.MINOR)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const isPending = duplicateVersion.isPending

  const sourceVersion = datastructure.versions.find(version => version.id === initialSourceVersionId)
  const allVersionNumbers = datastructure.versions.map(version => version.versionNumber)
  const versionNumbers = allVersionNumbers.filter((versionNumber): versionNumber is string => versionNumber !== null)
  const nextMajorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MAJOR)
  const nextMinorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MINOR, sourceVersion?.versionNumber)

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const handleCreateVersion = async () => {
    setErrorMessage(null)
    try {
      const response = await duplicateVersion.mutateAsync({
        data: { versionIncrement },
        endpoint: `/datastructures/${datastructure.id}/versions/${initialSourceVersionId}/duplicate`,
      })
      onVersionCreated(response.data)
      onClose()
    } catch (error) {
      setErrorMessage(duplicationErrorMessage(error, tVersions))
    }
  }

  return (
    <Dialog open onOpenChange={handleOpenChange}>
      <DialogContent data-testid="duplicateModal" aria-describedby={undefined} className="pb-4 sm:max-w-xl">
        <DialogHeader className="-mx-6 border-b px-6 pb-4">
          <DialogTitle>{t('title')}</DialogTitle>
        </DialogHeader>
        <VersionJumpSelector
          value={versionIncrement}
          onChange={setVersionIncrement}
          nextMajorVersion={nextMajorVersion}
          nextMinorVersion={nextMinorVersion}
        />
        {errorMessage && (
          <p role="alert" className="text-sm text-destructive">
            {errorMessage}
          </p>
        )}
        <DialogFooter className="-mx-6 items-center border-t px-6 pt-4 sm:justify-between">
          <span className="text-sm text-gray-600">{tVersionSelection('draftHint')}</span>
          <div className="flex gap-2">
            <Button data-testid="discardButton" type="button" variant="outline" disabled={isPending} onClick={onClose}>
              {tActions('cancel')}
            </Button>
            <Button data-testid="confirmButton" type="button" disabled={isPending} onClick={handleCreateVersion}>
              {tVersionSelection('createVersion')}
            </Button>
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
