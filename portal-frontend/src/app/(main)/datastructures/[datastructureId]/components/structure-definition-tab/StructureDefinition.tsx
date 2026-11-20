'use client'

import { useTranslations } from 'next-intl'

import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import type { RemoveTabAction } from '@/components/datastructure-editor/types/session'
import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { Button } from '@/components/ui/button'
import type { Datastructure } from '@/types/datastructures'

import type { DatastructureVersionActions } from '../../../hooks/useDatastructureVersionActions'
import type { useDatastructureEditor } from '../../hooks/useDatastructureEditor'

interface StructureDefinitionProps {
  editor: ReturnType<typeof useDatastructureEditor>
  datastructure: Datastructure
  isPageReadOnly: boolean
  canDelete: boolean
  versionActions: DatastructureVersionActions
}

export const StructureDefinition = (props: StructureDefinitionProps) => {
  const { editor, datastructure, isPageReadOnly, canDelete, versionActions } = props
  const t = useTranslations('datastructureVersions.editor')
  const tCommon = useTranslations('common')
  const { sessionManager, isModelReadOnly, loadedVersions } = editor
  const { activeSessionId, sessions } = sessionManager

  const summaryOf = (versionId: string) => datastructure.dataStructureVersions.find(version => version.id === versionId)

  const versionNumberOf = (versionId: string) =>
    summaryOf(versionId)?.version ?? loadedVersions[versionId]?.version ?? null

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

  const renderCanvasFallback = () => {
    if (sessions.length === 0) {
      return <p className="p-6 text-sm text-muted-foreground">{t('noVersions')}</p>
    }
    if (editor.hasActiveVersionError) {
      return (
        <div className="flex h-full flex-col items-center justify-center gap-3">
          <p className="text-sm text-muted-foreground">{tCommon('errors.loadingError')}</p>
          <Button type="button" variant="outline" onClick={() => editor.retryActiveVersion()}>
            {t('retry')}
          </Button>
        </div>
      )
    }
    if (editor.isActiveVersionLoading) return <LoadingSpinner className="h-full" />
    return null
  }

  return (
    <DatastructureEditor
      modelSessionManager={sessionManager}
      isReadOnly={isPageReadOnly || editor.isSaveInProgress}
      isActiveSessionReadOnly={!!activeSessionId && isModelReadOnly(activeSessionId)}
      isMultiSessionMode
      dataStructureName={datastructure.name}
      getVersionName={versionNumberOf}
      canExportDiagram
      canvasFallback={renderCanvasFallback()}
      onStartEmptyVersion={isPageReadOnly ? undefined : editor.startEmptyVersion}
      getRemoveAction={getRemoveAction}
    />
  )
}
