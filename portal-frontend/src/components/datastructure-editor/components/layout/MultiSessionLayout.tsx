'use client'

import { ReactFlowProvider } from '@xyflow/react'
import { useTranslations } from 'next-intl'
import { JSX, ReactNode, useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'

import { WarningModal } from '@/components/modals/warning-modal/WarningModal'

import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { ReadOnlyProvider, useReadOnly } from '../../hooks/use-read-only'
import {
  buildDiagramExport,
  buildDiagramFileName,
  DiagramImportError,
  type DiagramImportFile,
  downloadDiagramFile,
  readImportFile,
} from '../../services/diagramFileService'
import { DEFAULT_DIAGRAM_NAME, diagramReducer } from '../../services/diagramService'
import { SchemaExportError } from '../../services/jsonSchemaExportService'
import { SchemaImportError } from '../../services/jsonSchemaImportService'
import { rootFailureMessage } from '../../services/rootFailureMessage'
import { isLoadedSession } from '../../services/sessionService'
import { mergeStructureIntoDiagram } from '../../services/structureMergeService'
import type { DatastructureDiagram, MergeStructurePayload } from '../../types/diagram'
import type { DirtyField, UseMultiSessionReturn } from '../../types/session'
import { PropertyInspector } from '../inspector/PropertyInspector'
import { ElementPalette } from '../palette/ElementPalette'
import { ActiveDiagramProviderComponent } from '../providers/ActiveDiagramProvider'
import { TabBar } from '../tabs/TabBar'
import { TabContent } from '../tabs/TabContent'
import { Toolbar } from '../tabs/Toolbar'
import { ImportChoiceModal } from './ImportChoiceModal'

interface MultiSessionLayoutProps {
  className?: string
  externalSessionManager?: UseMultiSessionReturn
  isMultiSessionMode: boolean
  placeHolder?: JSX.Element
  toolbarContent?: ReactNode
  onImportFromDatastructure?: () => void
  dataStructureName?: string
  versionName?: string | null
  datastructureId?: string
  canExportDiagram?: boolean
  // Shown instead of canvas and properties panel.
  canvasFallback?: ReactNode
  isActiveSessionReadOnly?: boolean
}

const getImportErrorMessage = (error: unknown, t: (key: string) => string): string => {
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
    toolbarContent,
    onImportFromDatastructure,
    dataStructureName,
    versionName,
    datastructureId,
    canExportDiagram,
    canvasFallback,
    isActiveSessionReadOnly = false,
  } = props
  const { isReadOnly } = useReadOnly()
  const shouldAllowExport = canExportDiagram ?? Boolean(datastructureId)
  const t = useTranslations('datastructureEditor')
  const tCommon = useTranslations('common')
  const sessionManager = useMultiSessionManager({ sessionManager: externalSessionManager })
  const [isWarningModalOpen, setIsWarningModalOpen] = useState(false)
  const [isOverwriteModalOpen, setIsOverwriteModalOpen] = useState(false)
  const [pendingImport, setPendingImport] = useState<DiagramImportFile | null>(null)
  const fileImportSessionId = useRef<string | null>(null)
  const tLoad = useTranslations('datastructureEditor.loadStandard')
  const fileInputRef = useRef<HTMLInputElement>(null)

  const activeSessionId = useMemo(() => sessionManager.activeSessionId || '', [sessionManager.activeSessionId])
  // Tab management handlers
  const handleCreateSession = useCallback(() => {
    sessionManager.createSession({ name: DEFAULT_DIAGRAM_NAME })
  }, [sessionManager])

  const handleCloseSession = () => {
    setIsWarningModalOpen(true)
  }

  const handleConfirmCloseSession = () => {
    setIsWarningModalOpen(false)
    sessionManager.closeSession(activeSessionId)
  }

  const handleDiscardCloseSession = () => {
    setIsWarningModalOpen(false)
  }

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

  // The toolbar says which published structures the diagram was built from, so a diagram with pins
  // shows it even when it owns nothing else.
  const hasImportedStructures = (loadedActiveSession?.diagram.importedStructures?.length ?? 0) > 0
  const shouldShowToolBar = !!onImportFromDatastructure || hasImportedStructures || !!toolbarContent

  // An import writes after an await or a dialog, when the list of the render that started it can be outdated.
  const currentSessions = useRef(sessionManager.sessions)
  useLayoutEffect(() => {
    currentSessions.current = sessionManager.sessions
  }, [sessionManager.sessions])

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
      if (!session) return false
      const mergedDiagram = diagramReducer(session.diagram, { type: 'MERGE_STRUCTURE', payload })
      sessionManager.updateSessionDiagram(sessionId, mergedDiagram)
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

      const hasCustomName = Boolean(targetSession.name) && targetSession.name !== DEFAULT_DIAGRAM_NAME
      const targetName = hasCustomName ? targetSession.name : importedDiagram.name || targetSession.name
      const hasNameChanged = targetName !== targetSession.name

      const dirtyFields = new Set<DirtyField>([...targetSession.dirtyFields, 'model'])
      if (hasNameChanged) {
        dirtyFields.add('modelName')
      }

      sessionManager.setSession(targetSession.id, {
        ...targetSession,
        name: targetName,
        diagram: importedDiagram,
        isDirty: true,
        dirtyFields,
        lastModified: new Date(),
      })
      toast.success(t('import.success'))
    },
    [getLoadedSession, sessionManager, t, tLoad],
  )

  /**
   * Adds the file's classes beside the ones the diagram has, the way a standard structure is loaded:
   * a taken name gets a suffix, and the file's root becomes a part of the diagram's root. The layout
   * of the file is not kept — its classes are placed below what is drawn.
   */
  const addImportedDocument = useCallback(
    (sessionId: string | null, imported: DiagramImportFile) => {
      const targetSession = getLoadedSession(sessionId)
      if (!targetSession) {
        toast.warning(tLoad('targetGone'))
        return
      }

      let result
      try {
        result = mergeStructureIntoDiagram(
          targetSession.diagram,
          imported.document,
          imported.diagram.importedStructures ?? [],
        )
      } catch (error) {
        if (!(error instanceof SchemaImportError)) throw error
        toast.error(tLoad('unreadable', { construct: error.construct }))
        return
      }
      if (result.nodes.length === 0) {
        toast.warning(tLoad('emptyStructure'))
        return
      }

      sessionManager.setSession(targetSession.id, {
        ...targetSession,
        diagram: {
          ...targetSession.diagram,
          nodes: [...targetSession.diagram.nodes, ...result.nodes],
          edges: [...targetSession.diagram.edges, ...result.edges],
          importedStructures: result.importedStructures,
          isDirty: true,
          lastModified: new Date(),
        },
        isDirty: true,
        dirtyFields: new Set<DirtyField>([...targetSession.dirtyFields, 'model']),
        lastModified: new Date(),
      })
      for (const renamed of result.renamed) {
        toast.warning(tLoad('renamed', { from: renamed.from, to: renamed.to }))
      }
      toast.success(t('import.added'))
    },
    [getLoadedSession, sessionManager, t, tLoad],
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

  const handleExportClick = useCallback(() => {
    const currentActiveSession = sessionManager.getLoadedActiveSession()
    if (!currentActiveSession) return

    try {
      const fileName = buildDiagramFileName(dataStructureName || currentActiveSession.name, versionName)
      const exportDoc = buildDiagramExport(currentActiveSession.diagram)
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
  }, [sessionManager, dataStructureName, versionName, t])

  return (
    <ReadOnlyProvider isReadOnly={isReadOnly || isActiveSessionReadOnly}>
      <ActiveDiagramProviderComponent sessionManager={sessionManager}>
        <ReactFlowProvider>
          <div className={`h-full flex bg-gray-100 ${className}`}>
            {/* Element Palette - Left Sidebar */}
            <ElementPalette className="flex-shrink-0" />

            {/* Center Area with Tabs, Toolbar, and Canvas */}
            <div className="flex-1 flex flex-col min-w-0">
              {/* Tab Bar */}
              <TabBar
                sessions={sessionManager.sessions}
                activeSessionId={sessionManager.activeSessionId}
                onSelectSession={handleSelectSession}
                onCloseSession={handleCloseSession}
                onCreateSession={handleCreateSession}
                isMultiSessionMode={isMultiSessionMode}
                isActiveSessionLoaded={isActiveSessionLoaded}
                canChangeSessions={!isReadOnly}
                onImportClick={handleImportClick}
                getSessionDiagram={getSessionDiagram}
                mergeStructureIntoSession={mergeStructureIntoSession}
                onExportClick={shouldAllowExport ? handleExportClick : undefined}
              />

              {/* Toolbar */}
              {shouldShowToolBar && (
                <Toolbar onImportFromDatastructure={onImportFromDatastructure} content={toolbarContent} />
              )}

              {/* Tab Content Area */}
              <div className="flex-1 relative overflow-hidden">
                {canvasFallback ??
                  (shouldShowCanvas &&
                    sessionManager.sessions.map(session => (
                      <TabContent
                        key={session.id}
                        session={session}
                        isActive={session.id === sessionManager.activeSessionId}
                        placeHolder={placeHolder}
                      />
                    )))}
              </div>
            </div>

            {/* Property Inspector - Right Sidebar */}
            {shouldShowCanvas && !canvasFallback && <PropertyInspector className="flex-shrink-0" />}
          </div>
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
        <WarningModal
          title={t('closeTabModal.title')}
          description={t('closeTabModal.description')}
          confirmButtonTitle={tCommon('actions.close')}
          open={isWarningModalOpen}
          onOpenChange={() => setIsWarningModalOpen(false)}
          onDiscard={handleDiscardCloseSession}
          onConfirm={handleConfirmCloseSession}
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
      </ActiveDiagramProviderComponent>
    </ReadOnlyProvider>
  )
}
