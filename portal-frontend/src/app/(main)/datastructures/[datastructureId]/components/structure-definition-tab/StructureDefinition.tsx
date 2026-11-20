'use client'

import { useTranslations } from 'next-intl'

import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { Button } from '@/components/ui/button'
import type { Datastructure } from '@/types/datastructures'

import type { useDatastructureEditor } from '../../hooks/useDatastructureEditor'

interface StructureDefinitionProps {
  editor: ReturnType<typeof useDatastructureEditor>
  datastructure: Datastructure
  isPageReadOnly: boolean
}

export const StructureDefinition = (props: StructureDefinitionProps) => {
  const { editor, datastructure, isPageReadOnly } = props
  const t = useTranslations('datastructureVersions.editor')
  const tCommon = useTranslations('common')
  const { sessionManager, isModelReadOnly, loadedVersions } = editor
  const { activeSessionId, sessions } = sessionManager

  const activeVersionNumber = activeSessionId
    ? (datastructure.dataStructureVersions.find(version => version.id === activeSessionId)?.version ??
      loadedVersions[activeSessionId]?.version)
    : null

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
      isReadOnly={isPageReadOnly || editor.isSavingVersions}
      isActiveSessionReadOnly={!!activeSessionId && isModelReadOnly(activeSessionId)}
      isMultiSessionMode
      dataStructureName={datastructure.name}
      versionName={activeVersionNumber ?? null}
      canExportDiagram
      canvasFallback={renderCanvasFallback()}
      onStartEmptyVersion={isPageReadOnly ? undefined : editor.startEmptyVersion}
    />
  )
}
