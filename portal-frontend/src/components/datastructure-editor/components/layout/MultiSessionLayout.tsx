'use client'

import { ReactFlowProvider } from '@xyflow/react'
import { useTranslations } from 'next-intl'
import { JSX, ReactNode, useCallback, useLayoutEffect, useRef, useState } from 'react'
import { toast } from 'sonner'

import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { Button } from '@/components/ui/button'
import type { Translator } from '@/i18n/messageKeys'
import { DATASTRUCTURE_STATUS_TYPES, type DatastructureStatusType } from '@/types/datastructures'

import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { NodeExpansionProvider } from '../../hooks/use-node-expansion'
import { NodeHighlightProvider } from '../../hooks/use-node-highlight'
import { ReadOnlyProvider, useReadOnly } from '../../hooks/use-read-only'
import { StandardStructureImportProvider } from '../../hooks/use-standard-structure-import'
import {
  buildDiagramFileName,
  DiagramImportError,
  type DiagramImportFile,
  downloadDiagramFile,
  readImportFile,
} from '../../services/diagramFileService'
import { DEFAULT_DIAGRAM_NAME, withSideHandles } from '../../services/diagramService'
import { exportToJsonSchema, SchemaExportError } from '../../services/jsonSchemaExportService'
import { SchemaImportError } from '../../services/jsonSchemaImportService'
import { rootFailureMessage } from '../../services/rootFailureMessage'
import { isLoadedSession } from '../../services/sessionService'
import { mergeStructureIntoDiagram } from '../../services/structureMergeService'
import type { DatastructureDiagram, MergeStructurePayload } from '../../types/diagram'
import type {
  ActiveSessionState,
  DirtyField,
  ReadOnlyReason,
  RemoveTabAction,
  UseMultiSessionReturn,
} from '../../types/session'
import { InfoPanel } from '../info-panel/InfoPanel'
import type { VersionInfoSectionProps } from '../info-panel/VersionInfoSection'
import { PropertyInspector } from '../inspector/PropertyInspector'
import { ActiveDiagramProviderComponent } from '../providers/ActiveDiagramProvider'
import { TabBar } from '../tabs/TabBar'
import { TabContent } from '../tabs/TabContent'
import { Toolbar } from '../tabs/Toolbar'
import { ImportChoiceModal } from './ImportChoiceModal'
import { NoVersionsState } from './NoVersionsState'

interface MultiSessionLayoutProps {
  className?: string
  externalSessionManager?: UseMultiSessionReturn
  isMultiSessionMode: boolean
  placeHolder?: JSX.Element
  // Buttons shown in the toolbar above the canvas, built by the caller.
  toolbarActions?: ReactNode
  // Shown in the left info panel below the version information.
  infoPanelCustomElement?: ReactNode
  isPropertiesPanelInitiallyCollapsed?: boolean
  isElementsSectionInitiallyCollapsed?: boolean
  dataStructureName?: string
  versionName?: string | null
  getVersionName?: (sessionId: string) => string | null
  datastructureId?: string
  canExportDiagram?: boolean
  versionInfoSectionProps?: VersionInfoSectionProps
  // The saved status of the active version, not a changed one. A saved available version shows the read-only notice.
  savedStatus?: DatastructureStatusType
  // Shown instead of canvas and properties panel.
  activeSessionState?: ActiveSessionState
  onRetry?: () => void
  hasBottomBar?: boolean
  // An empty version shows first actions instead of the bottom bar and the properties panel.
  hasEmptyState?: boolean
  isActiveSessionReadOnly?: boolean
  readOnlyReason?: ReadOnlyReason
  onStartEmptyVersion?: () => void
  onDuplicate?: () => void
  getDuplicateAction?: (sessionId: string) => (() => void) | null
  getRemoveAction?: (sessionId: string) => RemoveTabAction | null
}

const getImportErrorMessage = (error: unknown, t: Translator<'datastructureEditor'>): string => {
  if (error instanceof DiagramImportError) {
    return t(`import.errors.${error.code}`)
  }
  return t('import.fileError')
}

export const MultiSessionLayout: React.FC<MultiSessionLayoutProps> = props => {
  const {
    className,
    externalSessionManager,
    isMultiSessionMode,
    placeHolder,
    toolbarActions,
    infoPanelCustomElement,
    isPropertiesPanelInitiallyCollapsed,
    isElementsSectionInitiallyCollapsed,
    dataStructureName,
    versionName,
    getVersionName,
    datastructureId,
    canExportDiagram,
    versionInfoSectionProps,
    savedStatus,
    activeSessionState,
    onRetry,
    hasBottomBar = true,
    hasEmptyState = false,
    isActiveSessionReadOnly = false,
    readOnlyReason,
    onStartEmptyVersion,
    onDuplicate,
    getDuplicateAction,
    getRemoveAction,
  } = props
  const { isReadOnly } = useReadOnly()
  const shouldAllowExport = canExportDiagram ?? Boolean(datastructureId)
  const t = useTranslations('datastructureEditor')
  const tCommon = useTranslations('common')
  const sessionManager = useMultiSessionManager({ sessionManager: externalSessionManager })
  const [isOverwriteModalOpen, setIsOverwriteModalOpen] = useState(false)
  const [pendingImport, setPendingImport] = useState<DiagramImportFile | null>(null)
  const fileImportSessionId = useRef<string | null>(null)
  const tLoad = useTranslations('datastructureEditor.loadStandard')
  const fileInputRef = useRef<HTMLInputElement>(null)

  const handleSelectSession = useCallback(
    (sessionId: string) => {
      sessionManager.switchToSession(sessionId)
    },
    [sessionManager],
  )

  const activeSession = sessionManager.getActiveSession()
  const loadedActiveSession = sessionManager.getLoadedActiveSession()
  const isActiveSessionLoaded = loadedActiveSession !== null
  const shouldShowCanvas = !activeSession || isActiveSessionLoaded
  const isEmptyStateShown = hasEmptyState && loadedActiveSession?.diagram.nodes.length === 0

  // An import writes after an await or a dialog, when the list of the render that started it can be outdated.
  const currentSessions = useRef(sessionManager.sessions)
  useLayoutEffect(() => {
    currentSessions.current = sessionManager.sessions
  }, [sessionManager.sessions])
  const isCurrentlyReadOnly = useRef(isReadOnly)
  useLayoutEffect(() => {
    isCurrentlyReadOnly.current = isReadOnly
  }, [isReadOnly])

  const getLoadedSession = useCallback((sessionId: string | null) => {
    const session = currentSessions.current.find(candidate => candidate.id === sessionId)
    return session && isLoadedSession(session) ? session : null
  }, [])

  const getSessionDiagram = useCallback(
    (sessionId: string) => getLoadedSession(sessionId)?.diagram ?? null,
    [getLoadedSession],
  )

  const mergeStructureIntoSession = useCallback(
    (sessionId: string, payload: MergeStructurePayload) => {
      const session = getLoadedSession(sessionId)
      if (!session || isCurrentlyReadOnly.current) return false
      sessionManager.applyDiagramAction(sessionId, { type: 'MERGE_STRUCTURE', payload })
      sessionManager.markSessionDirty(sessionId, 'model')
      return true
    },
    [getLoadedSession, sessionManager],
  )

  const applyImportedDiagram = useCallback(
    (sessionId: string | null, importedDiagram: DatastructureDiagram) => {
      const targetSession = getLoadedSession(sessionId)
      if (!targetSession) {
        toast.warning(tLoad('targetGone'))
        return
      }
      if (isCurrentlyReadOnly.current) return

      const fileModelName = importedDiagram.name
      const modelName =
        fileModelName && fileModelName !== DEFAULT_DIAGRAM_NAME ? fileModelName : targetSession.diagram.name
      const hasNameChanged = modelName !== targetSession.diagram.name

      const dirtyFields = new Set<DirtyField>([...targetSession.dirtyFields, 'model'])
      if (hasNameChanged) {
        dirtyFields.add('modelName')
      }

      sessionManager.setSession(targetSession.id, {
        ...targetSession,
        diagram: withSideHandles({ ...importedDiagram, name: modelName }),
        isDirty: true,
        dirtyFields,
        lastModified: new Date(),
      })
      toast.success(t('import.success'))
    },
    [getLoadedSession, sessionManager, t, tLoad],
  )

  // Adds the file's classes beside the ones the diagram has: a taken name gets a suffix, and the
  // file's root becomes a part of the diagram's root. The layout of the file is not kept, its
  // classes are placed below what is drawn.
  const addImportedDocument = useCallback(
    (sessionId: string | null, imported: DiagramImportFile) => {
      const targetSession = getLoadedSession(sessionId)
      if (!targetSession) {
        toast.warning(tLoad('targetGone'))
        return
      }
      if (isCurrentlyReadOnly.current) return

      let result
      try {
        // A file pins no published structure.
        result = mergeStructureIntoDiagram(targetSession.diagram, imported.document, [])
      } catch (error) {
        if (!(error instanceof SchemaImportError)) throw error
        toast.error(tLoad('unreadable', { construct: error.construct }))
        return
      }
      if (result.nodes.length === 0) {
        toast.warning(tLoad('emptyStructure'))
        return
      }

      mergeStructureIntoSession(targetSession.id, {
        nodes: result.nodes,
        edges: result.edges,
        importedStructures: result.importedStructures,
      })
      for (const renamed of result.renamed) {
        toast.warning(tLoad('renamed', { from: renamed.from, to: renamed.to }))
      }
      toast.success(t('import.added'))
    },
    [getLoadedSession, mergeStructureIntoSession, t, tLoad],
  )

  const handleImportClick = useCallback(() => {
    fileImportSessionId.current = sessionManager.activeSessionId
    if (fileInputRef.current) {
      fileInputRef.current.value = ''
      fileInputRef.current.click()
    }
  }, [sessionManager.activeSessionId])

  const handleFileChange = useCallback(
    async (e: React.ChangeEvent<HTMLInputElement>) => {
      const file = e.target.files?.[0]
      if (!file) return

      try {
        const imported = await readImportFile(file)
        const sessionId = fileImportSessionId.current
        const hasExistingNodes = (getLoadedSession(sessionId)?.diagram.nodes.length || 0) > 0

        if (hasExistingNodes) {
          setPendingImport(imported)
          setIsOverwriteModalOpen(true)
        } else {
          applyImportedDiagram(sessionId, imported.diagram)
        }
      } catch (error) {
        if (!(error instanceof DiagramImportError)) {
          console.error('Diagram import failed', error)
        }
        toast.error(getImportErrorMessage(error, t))
      }
    },
    [getLoadedSession, applyImportedDiagram, t],
  )

  const handleExportSession = useCallback(
    (sessionId: string) => {
      const session = getLoadedSession(sessionId)
      if (!session) return

      try {
        const sessionVersionName = getVersionName ? getVersionName(sessionId) : versionName
        const fileName = buildDiagramFileName(dataStructureName || session.name, sessionVersionName)
        const exportDoc = exportToJsonSchema(session.diagram)
        downloadDiagramFile(exportDoc, fileName)
        toast.success(t('export.success'))
      } catch (error) {
        if (error instanceof SchemaExportError) {
          toast.error(rootFailureMessage(t, error.failure))
          return
        }
        console.error('Diagram export failed', error)
        toast.error(t('export.error'))
      }
    },
    [getLoadedSession, getVersionName, dataStructureName, versionName, t],
  )

  const readOnlyNotice =
    savedStatus === DATASTRUCTURE_STATUS_TYPES.AVAILABLE
      ? t(versionInfoSectionProps?.isInUse ? 'readOnlyNotice.inUse' : 'readOnlyNotice.available')
      : null

  const renderActiveSessionState = () => {
    if (activeSessionState === 'loading') return <LoadingSpinner className="h-full" />
    if (activeSessionState === 'error') {
      return (
        <div className="flex h-full flex-col items-center justify-center gap-3">
          <p className="text-sm text-muted-foreground">{tCommon('errors.loadingError')}</p>
          <Button type="button" variant="outline" onClick={onRetry}>
            {t('activeSession.retry')}
          </Button>
        </div>
      )
    }
    return <NoVersionsState onStartEmptyVersion={onStartEmptyVersion} isReadOnly={isReadOnly} />
  }

  return (
    <ReadOnlyProvider isReadOnly={isReadOnly || isActiveSessionReadOnly}>
      <ActiveDiagramProviderComponent sessionManager={sessionManager}>
        <CanvasActionsProvider
          onImportFileClick={handleImportClick}
          getSessionDiagram={getSessionDiagram}
          mergeStructureIntoSession={mergeStructureIntoSession}
        >
          <ReactFlowProvider>
            <StandardStructureImportProvider>
              <NodeHighlightProvider>
                <div className={`h-full flex flex-col bg-gray-100 ${className}`}>
                  {/* Without versions the state in the middle offers "New version". */}
                  {activeSessionState !== 'noVersions' && (
                    <TabBar
                      sessions={sessionManager.sessions}
                      activeSessionId={sessionManager.activeSessionId}
                      onSelectSession={handleSelectSession}
                      isMultiSessionMode={isMultiSessionMode}
                      isNewVersionDisabled={isReadOnly}
                      onStartEmptyVersion={onStartEmptyVersion}
                      onDuplicate={onDuplicate}
                      onExportSession={shouldAllowExport ? handleExportSession : undefined}
                      getDuplicateAction={getDuplicateAction}
                      getRemoveAction={getRemoveAction}
                      isRemoveDisabled={isReadOnly}
                    />
                  )}

                  <div className="flex flex-1 min-h-0">
                    {(versionInfoSectionProps || infoPanelCustomElement) && (
                      <InfoPanel
                        versionInfoSectionProps={versionInfoSectionProps}
                        customElement={infoPanelCustomElement}
                        isElementsSectionInitiallyCollapsed={isElementsSectionInitiallyCollapsed}
                        isActiveSessionLoaded={isActiveSessionLoaded}
                        className="flex-shrink-0"
                      />
                    )}

                    <div className="flex-1 flex flex-col min-w-0">
                      {toolbarActions && <Toolbar>{toolbarActions}</Toolbar>}

                      {readOnlyNotice && (
                        <p className="border-b border-gray-200 bg-white px-4 py-2 text-sm text-muted-foreground">
                          {readOnlyNotice}
                        </p>
                      )}

                      <div className="flex-1 relative overflow-hidden">
                        {activeSessionState ? (
                          renderActiveSessionState()
                        ) : (
                          // Every version opens with all nodes expanded.
                          <NodeExpansionProvider key={sessionManager.activeSessionId}>
                            {shouldShowCanvas &&
                              sessionManager.sessions.map(session => (
                                <TabContent
                                  key={session.id}
                                  session={session}
                                  isActive={session.id === sessionManager.activeSessionId}
                                  placeHolder={placeHolder}
                                  hasBottomBar={hasBottomBar}
                                  hasEmptyState={hasEmptyState}
                                />
                              ))}
                          </NodeExpansionProvider>
                        )}
                      </div>
                    </div>

                    {shouldShowCanvas && !activeSessionState && !isEmptyStateShown && (
                      <PropertyInspector
                        className="flex-shrink-0"
                        readOnlyReason={readOnlyReason}
                        isInitiallyCollapsed={isPropertiesPanelInitiallyCollapsed}
                      />
                    )}
                  </div>
                </div>
              </NodeHighlightProvider>
            </StandardStructureImportProvider>
          </ReactFlowProvider>
          <input
            type="file"
            ref={fileInputRef}
            onChange={handleFileChange}
            accept=".json,application/json"
            className="hidden"
            aria-hidden="true"
            data-testid="diagram-file-input"
          />
          <ImportChoiceModal
            isOpen={isOverwriteModalOpen}
            onCancel={() => {
              setIsOverwriteModalOpen(false)
              setPendingImport(null)
            }}
            onAdd={() => {
              if (pendingImport) addImportedDocument(fileImportSessionId.current, pendingImport)
              setPendingImport(null)
              setIsOverwriteModalOpen(false)
            }}
            onReplace={() => {
              if (pendingImport) applyImportedDiagram(fileImportSessionId.current, pendingImport.diagram)
              setPendingImport(null)
              setIsOverwriteModalOpen(false)
            }}
          />
        </CanvasActionsProvider>
      </ActiveDiagramProviderComponent>
    </ReadOnlyProvider>
  )
}
