'use client'

import { useTranslations } from 'next-intl'
import { useId, useState } from 'react'

import { useDuplicateDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { STATUS_ICONS } from '@/components/status/status-badge/StatusBadge'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import {
  DatastructuresListData,
  DatastructureVersion,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { duplicationErrorMessage, nextVersionNumber, versionLabel } from '@/utils/datastructures'

import { VersionJumpSelector } from '../version-jump/VersionJumpSelector'

interface DuplicateModalProps {
  datastructure: DatastructuresListData
  initialSourceVersionId: string
  onClose: () => void
  onVersionCreated: (version: DatastructureVersion) => void
}

interface SourceVersionDetailsProps {
  version: DatastructuresListData
  isLatest: boolean
}

const SourceVersionDetails = (props: SourceVersionDetailsProps) => {
  const { version, isLatest } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tStatus = useTranslations('common.status')
  const StatusIcon = version.status ? STATUS_ICONS[version.status] : null

  return (
    <>
      {isLatest && <Badge variant="outline">{t('latest')}</Badge>}
      {version.status && StatusIcon && (
        <span className="flex items-center gap-1.5 text-muted-foreground">
          <StatusIcon className="size-4 text-muted-foreground" aria-hidden />
          {tStatus(version.status)}
        </span>
      )}
    </>
  )
}

export const DuplicateModal = (props: DuplicateModalProps) => {
  const { datastructure, initialSourceVersionId, onClose, onVersionCreated } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tVersionSelection = useTranslations('datastructureEditor.versionSelection')
  const tVersions = useTranslations('datastructureVersions')
  const tActions = useTranslations('common.actions')
  const tCommon = useTranslations('common')
  const basedOnLabelId = useId()
  const duplicateVersion = useDuplicateDatastructureVersion()
  const [sourceVersionId, setSourceVersionId] = useState(initialSourceVersionId)
  const [versionIncrement, setVersionIncrement] = useState<VersionIncrement>(VERSION_INCREMENTS.MINOR)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const isPending = duplicateVersion.isPending

  const sourceVersion = datastructure.versions.find(version => version.id === sourceVersionId)
  const latestVersionId = datastructure.versions.find(version => version.versionNumber !== null)?.id
  const labelOf = (version: DatastructuresListData) => versionLabel(version.versionNumber, tCommon('status.DRAFT'))
  const allVersionNumbers = datastructure.versions.map(version => version.versionNumber)
  const versionNumbers = allVersionNumbers.filter((versionNumber): versionNumber is string => versionNumber !== null)
  const nextMajorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MAJOR)
  const nextMinorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MINOR, sourceVersion?.versionNumber)

  const handleSourceVersionChange = (versionId: string) => {
    setSourceVersionId(versionId)
    setErrorMessage(null)
  }

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const handleCreateVersion = async () => {
    setErrorMessage(null)
    try {
      const response = await duplicateVersion.mutateAsync({
        data: { versionIncrement },
        endpoint: `/datastructures/${datastructure.id}/versions/${sourceVersionId}/duplicate`,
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
        <div className="flex flex-col gap-3">
          <span id={basedOnLabelId} className="text-sm font-medium">
            {t('basedOn')}
          </span>
          <Select value={sourceVersionId} onValueChange={handleSourceVersionChange} disabled={isPending}>
            <SelectTrigger aria-labelledby={basedOnLabelId} className="w-full">
              <SelectValue>{sourceVersion && labelOf(sourceVersion)}</SelectValue>
              {sourceVersion && (
                <span className="ml-auto flex items-center gap-2">
                  <SourceVersionDetails version={sourceVersion} isLatest={sourceVersion.id === latestVersionId} />
                </span>
              )}
            </SelectTrigger>
            <SelectContent>
              {datastructure.versions.map(version => (
                <SelectItem
                  key={version.id}
                  value={version.id}
                  suffix={<SourceVersionDetails version={version} isLatest={version.id === latestVersionId} />}
                >
                  {labelOf(version)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>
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
