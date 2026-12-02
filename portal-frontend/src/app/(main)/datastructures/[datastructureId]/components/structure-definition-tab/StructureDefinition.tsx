'use client'

import { useTranslations } from 'next-intl'
import { useState } from 'react'

import type { VersionInfoSectionProps } from '@/components/datastructure-editor/components/info-panel/VersionInfoSection'
import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import type { RemoveTabAction } from '@/components/datastructure-editor/types/session'
import { InfoModal } from '@/components/modals/info-modal/InfoModal'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DatastructureVersionFormAvailableSchema,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { highestNumberedVersion } from '@/utils/datastructures'

import { VersionSelectionModal } from '../../../components/version-selection-modal/VersionSelectionModal'
import type { DatastructureVersionActions } from '../../../hooks/useDatastructureVersionActions'
import type { useDatastructureEditor } from '../../hooks/useDatastructureEditor'

interface StructureDefinitionProps {
  editor: ReturnType<typeof useDatastructureEditor>
  datastructure: Datastructure
  isPageReadOnly: boolean
  canDelete: boolean
  canRelease: boolean
  versionActions: DatastructureVersionActions
  onDuplicateVersion?: (versionId: string | null) => void
}

export const StructureDefinition = (props: StructureDefinitionProps) => {
  const { editor, datastructure, isPageReadOnly, canDelete, canRelease, versionActions, onDuplicateVersion } = props
  const tCommon = useTranslations('common')
  const tEditor = useTranslations('datastructureEditor')
  const [isVersionSelectionOpen, setIsVersionSelectionOpen] = useState(false)
  const { sessionManager, isModelReadOnly, isStatusReadOnly, loadedVersions } = editor
  const { activeSessionId, sessions } = sessionManager

  const summaryOf = (versionId: string) => datastructure.dataStructureVersions.find(version => version.id === versionId)

  const versionNumberOf = (versionId: string) =>
    summaryOf(versionId)?.version ?? loadedVersions[versionId]?.version ?? null

  const handleStartEmptyVersion = () => {
    if (editor.isFirstVersion) {
      editor.startEmptyVersion(VERSION_INCREMENTS.MAJOR)
      return
    }
    setIsVersionSelectionOpen(true)
  }

  const closeVersionSelection = () => setIsVersionSelectionOpen(false)

  const handleConfirmVersionSelection = (versionIncrement: VersionIncrement) => {
    editor.startEmptyVersion(versionIncrement)
    closeVersionSelection()
  }

  const getRemoveAction = (versionId: string): RemoveTabAction | null => {
    if (isPageReadOnly) return null
    if (editor.isNewVersion(versionId)) {
      return {
        kind: 'discard',
        onSelect: () =>
          versionActions.requestDeletion({
            datastructureId: datastructure.id,
            versionId,
            inUse: false,
            deleteLocally: () => editor.removeNewVersion(versionId),
          }),
      }
    }
    if (!canDelete || editor.isPendingVersion(versionId)) return null
    return {
      kind: 'delete',
      onSelect: () =>
        versionActions.requestDeletion({
          datastructureId: datastructure.id,
          versionId,
          inUse: summaryOf(versionId)?.inUse ?? false,
        }),
    }
  }

  const canDuplicate = !!onDuplicateVersion && !isPageReadOnly
  const hasNumberedVersion = highestNumberedVersion(datastructure.dataStructureVersions) !== null

  const handleDuplicate = canDuplicate && hasNumberedVersion ? () => onDuplicateVersion(null) : undefined

  const getDuplicateAction = (versionId: string) => {
    if (!canDuplicate || editor.isNewVersion(versionId) || editor.isPendingVersion(versionId)) return null
    return () => onDuplicateVersion(versionId)
  }

  const activeSessionState = (() => {
    // The tabs of the versions are created after the first render.
    if (sessions.length === 0) return datastructure.dataStructureVersions.length > 0 ? 'loading' : 'noVersions'
    if (editor.hasActiveVersionError) return 'error'
    if (editor.isActiveVersionLoading) return 'loading'
    return undefined
  })()

  const versionInfoSectionPropsOf = (versionId: string): VersionInfoSectionProps => {
    const { description, status } = editor.getVersionMetadata(versionId)
    const summary = summaryOf(versionId)
    const formData = editor.getVersionFormData(versionId)
    return {
      version: versionNumberOf(versionId),
      description,
      status,
      isInUse: summary?.inUse ?? false,
      isInUseByReleased: summary?.inUseByReleased ?? false,
      descriptionError: editor.getDescriptionError(versionId),
      onDescriptionChange: value => editor.setDescription(versionId, value),
      onStatusChange: newStatus => editor.setStatus(versionId, newStatus),
      isDescriptionReadOnly: isModelReadOnly(versionId) || !editor.isActiveSessionReady,
      isStatusReadOnly: isStatusReadOnly(versionId) || !editor.isActiveSessionReady,
      canStage: !!formData && DatastructureVersionFormAvailableSchema.safeParse(formData).success,
      canRelease,
      availableHint: canRelease ? undefined : tCommon('messages.releasePermissionRequiredHint'),
    }
  }

  return (
    <>
      <DatastructureEditor
        modelSessionManager={sessionManager}
        isReadOnly={isPageReadOnly || editor.isSaveInProgress}
        isActiveSessionReadOnly={!!activeSessionId && isModelReadOnly(activeSessionId)}
        readOnlyReason={activeSessionId && editor.isStandardVersion(activeSessionId) ? 'standard' : undefined}
        isMultiSessionMode
        hasEmptyState
        dataStructureName={datastructure.name}
        getVersionName={versionNumberOf}
        canExportDiagram
        versionInfoSectionProps={activeSessionId ? versionInfoSectionPropsOf(activeSessionId) : undefined}
        savedStatus={
          activeSessionId && editor.isVersionAvailable(activeSessionId)
            ? DATASTRUCTURE_STATUS_TYPES.AVAILABLE
            : DATASTRUCTURE_STATUS_TYPES.DRAFT
        }
        activeSessionState={activeSessionState}
        onRetry={() => void editor.retryActiveVersion()}
        onStartEmptyVersion={isPageReadOnly || !editor.canStartEmpty ? undefined : handleStartEmptyVersion}
        onDuplicate={handleDuplicate}
        getDuplicateAction={getDuplicateAction}
        getRemoveAction={getRemoveAction}
      />
      <InfoModal
        open={editor.isDraftBlockedNoticeOpen}
        title={tCommon('draftBlockedModal.title')}
        description={tCommon('draftBlockedModal.description')}
        onClose={editor.closeDraftBlockedNotice}
      />
      <VersionSelectionModal
        isOpen={isVersionSelectionOpen}
        title={tEditor('newVersion.startEmpty')}
        nextMajorVersion={editor.nextVersionNumbers.major}
        nextMinorVersion={editor.nextVersionNumbers.minor}
        onCancel={closeVersionSelection}
        onConfirm={handleConfirmVersionSelection}
      />
    </>
  )
}
