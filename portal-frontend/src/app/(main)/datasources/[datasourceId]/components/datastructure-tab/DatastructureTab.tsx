import { RowSelectionState } from '@tanstack/react-table'
import { Trash2, Upload } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode, useEffect, useMemo, useState } from 'react'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import type { VersionInfoSectionProps } from '@/components/datastructure-editor/components/info-panel/VersionInfoSection'
import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import { diagramReducer } from '@/components/datastructure-editor/services/diagramService'
import type { DatastructureDiagram } from '@/components/datastructure-editor/types/diagram'
import type {
  ActiveSessionState,
  DiagramSession,
  LoadedDiagramSession,
  UseMultiSessionReturn,
} from '@/components/datastructure-editor/types/session'
import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { STATUS_ICONS } from '@/components/status/status-badge/StatusBadge'
import { InfoBox } from '@/components/text-box/TextBox'
import { Button } from '@/components/ui/button'
import { HTTP_METHODS } from '@/const/connectors'
import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { HttpApiCallForm } from '@/types/httpApiCalls'
import { formatPathWithQuery } from '@/utils/connectors'
import { getSelectedDatastructureVersion } from '@/utils/datasources'
import {
  buildSessionFromVersion,
  getDatastructureVersionHref,
  getDatastructureVersionOrigin,
  versionInfoOriginLabel,
} from '@/utils/datastructures'

import { DataModelImportModal } from './DataModelImportModal'
import { DatastructureTabInfo, DatastructureVersionMeta } from './datastructureTabs'
import { ApiCallUsage, DatastructureUsage } from './DatastructureUsage'

interface DatastructureTabProps {
  datasourceTitle: string
  tabs: DatastructureTabInfo[]
  // Key: tab `versionKey`. Name, version and status for the tab label.
  versionMeta: ReadonlyMap<string, DatastructureVersionMeta>
  isReadOnly: boolean
  isDatasourceInUseByReleased: boolean
  isDatasourceReleased: boolean
  // Assigns or removes (versionId null) the Data structure of a tab.
  onAssignVersion: (tab: DatastructureTabInfo, versionId: string | null, datastructureId: string | null) => void
  // Undefined when the connector has no API calls.
  apiCalls?: HttpApiCallForm[]
  onOpenApiCall: (apiCallIndex: number) => void
}

const PLACEHOLDER_DATE = new Date(0)

export const DatastructureTab = (props: DatastructureTabProps) => {
  const { datasourceTitle, tabs, versionMeta, isReadOnly, isDatasourceInUseByReleased, isDatasourceReleased } = props
  const { onAssignVersion, apiCalls, onOpenApiCall } = props
  const t = useTranslations('datasources.dataModel.placeholder')
  const tRestricted = useTranslations('datasources.dataModel.restricted')
  const tDataModel = useTranslations('datasources.dataModel')
  const tVersions = useTranslations('datastructureVersions')
  const tActions = useTranslations('common.actions')
  const { hasScopedPermission } = usePermissions()

  const canImport = !isDatasourceInUseByReleased && !isDatasourceReleased && !isReadOnly
  const [isImportModalOpen, setIsImportModalOpen] = useState(false)
  const [activeVersionKey, setActiveVersionKey] = useState<string>(() => tabs[0]?.versionKey ?? '')

  const activeTab = tabs.find(tab => tab.versionKey === activeVersionKey) ?? tabs[0] ?? null

  useEffect(() => {
    if (tabs.length > 0 && !tabs.some(tab => tab.versionKey === activeVersionKey)) {
      setActiveVersionKey(tabs[0].versionKey)
    }
  }, [tabs, activeVersionKey])

  const canReadActiveDatastructure =
    !!activeTab?.datastructureId &&
    hasScopedPermission(
      PERMISSION_NAMES.DATASTRUCTURE_READ,
      ASSIGNMENT_SCOPE_TYPES.DATASTRUCTURE,
      activeTab.datastructureId,
    )
  const isActiveRestricted = !!activeTab?.versionId && !canReadActiveDatastructure

  const isActiveVersionReadable = !!activeTab?.versionId && canReadActiveDatastructure
  const {
    data: versionResponse,
    isError: hasActiveVersionError,
    refetch: refetchActiveVersion,
  } = useGetDatastructureVersion({
    datastructureId: activeTab?.datastructureId ?? '',
    versionId: activeTab?.versionId ?? '',
    isEnabled: isActiveVersionReadable,
  })
  // The query keeps the previous version as placeholder while the next one loads.
  const fetchedVersion = versionResponse?.data?.id === activeTab?.versionId ? versionResponse?.data : undefined
  const activeVersionData = isActiveVersionReadable ? (fetchedVersion ?? null) : null

  const getActiveSessionState = (): ActiveSessionState | undefined => {
    if (!isActiveVersionReadable) return undefined
    if (hasActiveVersionError) return 'error'
    if (!activeVersionData) return 'loading'
    return undefined
  }

  const nameOf = (tab: DatastructureTabInfo) =>
    versionMeta.get(tab.versionKey)?.name ?? (tab.isDefault ? tDataModel('defaultTab') : tDataModel('unnamed'))

  const accessibleNameOf = (tab: DatastructureTabInfo) => {
    const version = versionMeta.get(tab.versionKey)?.version
    return version ? `${nameOf(tab)} ${version}` : nameOf(tab)
  }

  const labelOf = (tab: DatastructureTabInfo): ReactNode => {
    const meta = versionMeta.get(tab.versionKey)
    const StatusIcon = meta?.status ? STATUS_ICONS[meta.status] : null
    return (
      <span className="flex items-center gap-2">
        {StatusIcon && <StatusIcon className="size-4 shrink-0 text-muted-foreground" aria-hidden />}
        <span className="max-w-40 truncate">{nameOf(tab)}</span>
        {meta?.version && <span className="font-mono text-xs text-muted-foreground">{meta.version}</span>}
      </span>
    )
  }

  const baseActiveSession = useMemo<LoadedDiagramSession | null>(() => {
    if (!activeTab) return null
    return buildSessionFromVersion(activeVersionData, activeTab.versionKey)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeVersionData, activeTab?.versionKey])

  // Selection state of the active diagram, bound to the session it was built from.
  const [editedDiagram, setEditedDiagram] = useState<{
    base: LoadedDiagramSession
    diagram: DatastructureDiagram
  } | null>(null)
  const activeDiagram =
    baseActiveSession && editedDiagram?.base === baseActiveSession
      ? editedDiagram.diagram
      : (baseActiveSession?.diagram ?? null)

  const activeSession = useMemo<LoadedDiagramSession | null>(() => {
    if (!baseActiveSession) return null
    return activeDiagram ? { ...baseActiveSession, diagram: activeDiagram } : baseActiveSession
  }, [baseActiveSession, activeDiagram])

  const sessions = useMemo<DiagramSession[]>(
    () =>
      tabs.map(tab => {
        if (tab.versionKey === activeTab?.versionKey && activeSession) {
          return { ...activeSession, name: accessibleNameOf(tab), tabLabel: labelOf(tab) }
        }
        return {
          id: tab.versionKey,
          name: accessibleNameOf(tab),
          tabLabel: labelOf(tab),
          isLoaded: false,
          isDirty: false,
          dirtyFields: new Set(),
          lastModified: PLACEHOLDER_DATE,
          created: PLACEHOLDER_DATE,
        }
      }),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [tabs, activeTab?.versionKey, activeSession, versionMeta],
  )

  const sessionManager = useMemo<UseMultiSessionReturn>(() => {
    const active = sessions.find(session => session.id === activeTab?.versionKey) ?? null
    const loadedActive = active?.isLoaded ? active : null
    const noop = () => undefined
    const updateActiveDiagram = (sessionId: string, diagram: DatastructureDiagram) => {
      if (sessionId !== activeTab?.versionKey || !baseActiveSession) return
      setEditedDiagram({ base: baseActiveSession, diagram })
    }
    const applyToActiveDiagram = (sessionId: string, action: Parameters<typeof diagramReducer>[1]) => {
      if (sessionId !== activeTab?.versionKey || !baseActiveSession) return
      setEditedDiagram(current => {
        const diagram = current?.base === baseActiveSession ? current.diagram : baseActiveSession.diagram
        return { base: baseActiveSession, diagram: diagramReducer(diagram, action) }
      })
    }
    return {
      sessions,
      activeSessionId: activeTab?.versionKey ?? null,
      activeSession: active,
      createSession: () => '',
      closeSession: noop,
      setSession: noop,
      switchToSession: setActiveVersionKey,
      updateSessionName: noop,
      updateSessionDiagram: updateActiveDiagram,
      applyDiagramAction: applyToActiveDiagram,
      markSessionDirty: noop,
      markSessionClean: noop,
      markFieldClean: noop,
      loadSession: noop,
      replaceSession: noop,
      getActiveSession: () => active,
      getLoadedActiveSession: () => loadedActive,
      getAllSessions: () => sessions,
    }
  }, [sessions, activeTab?.versionKey, baseActiveSession])

  const handleImportFromDatastructure = () => setIsImportModalOpen(true)

  const handleSelectVersion = (selection: RowSelectionState) => {
    if (activeTab) {
      const { datastructureId, versionId } = getSelectedDatastructureVersion(selection)
      onAssignVersion(activeTab, versionId, datastructureId)
      // The tab of the imported version stays open.
      if (datastructureId && versionId) setActiveVersionKey(`${datastructureId}/${versionId}`)
    }
    setIsImportModalOpen(false)
  }

  const handleRemove = () => {
    if (activeTab) onAssignVersion(activeTab, null, null)
  }

  const hasRemovableVersion = !!activeTab?.versionId

  const isBaseStructureTab = !!apiCalls && !!activeTab?.isDefault

  const toolbarActions =
    isBaseStructureTab || canImport ? (
      <>
        {isBaseStructureTab && (
          <span className="mr-auto text-sm font-semibold text-foreground">{tDataModel('defaultHint')}</span>
        )}
        {canImport && hasRemovableVersion && (
          <Button type="button" variant="ghost" size="sm" onClick={handleRemove}>
            <Trash2 />
            {tActions('remove')}
          </Button>
        )}
        {canImport && (
          <Button type="button" variant="outline" size="sm" onClick={handleImportFromDatastructure}>
            <Upload />
            {tActions('import')}
          </Button>
        )}
      </>
    ) : undefined

  const usedByApiCalls: ApiCallUsage[] | undefined =
    apiCalls && activeTab
      ? activeTab.apiCallIndexes.map(index => {
          const apiCall = apiCalls[index]
          return {
            index,
            name: apiCall?.name ?? '',
            method: apiCall?.method ?? HTTP_METHODS.GET,
            pathWithQuery: formatPathWithQuery(apiCall?.path ?? '', apiCall?.queryParameters ?? []),
          }
        })
      : undefined
  const versionHref =
    activeTab?.datastructureId && activeTab.versionId && canReadActiveDatastructure
      ? getDatastructureVersionHref(activeTab.datastructureId, activeTab.versionId)
      : undefined
  const infoPanelCustomElement =
    usedByApiCalls || versionHref ? (
      <DatastructureUsage apiCalls={usedByApiCalls} versionHref={versionHref} onOpenApiCall={onOpenApiCall} />
    ) : undefined

  const versionInfoSectionProps: VersionInfoSectionProps | undefined = activeVersionData
    ? {
        datastructureName: activeVersionData.dataStructure.name,
        version: activeVersionData.version,
        description: activeVersionData.description ?? '',
        status: activeVersionData.dataStructureVersionStatus,
        origin: versionInfoOriginLabel(getDatastructureVersionOrigin(activeVersionData), tVersions),
        isInUse: activeVersionData.inUse ?? false,
        isInUseByReleased: activeVersionData.inUseByReleased ?? false,
      }
    : undefined

  const DatastructureCanvasPlaceholder = (
    <div className="text-center">
      <p className="text-xl text-foreground font-semibold mb-2">{t('title')}</p>
      <p className="text-muted-foreground text-sm mb-6">{t('description1')}</p>
      <p className="text-muted-foreground text-sm font-bold mb-2">{t('noDatastructures')}</p>
      <ol className="list-decimal list-inside text-center">
        <li className="text-muted-foreground text-sm">{t('creationSteps.step1')}</li>
        <li className="text-muted-foreground text-sm">
          {t.rich('creationSteps.step2', {
            link: chunks => (
              <GuardedLink className="underline" href="/datastructures">
                {chunks}
              </GuardedLink>
            ),
          })}
        </li>
        <li className="text-muted-foreground text-sm">{t('creationSteps.step3')}</li>
      </ol>
    </div>
  )

  const RestrictedPlaceholder = (
    <div className="text-center">
      <p className="text-xl text-foreground font-semibold mb-2">{tRestricted('title')}</p>
      <p className="text-muted-foreground text-sm">{tRestricted('description')}</p>
    </div>
  )

  const selectedVersionId =
    activeTab?.datastructureId && activeTab?.versionId ? `${activeTab.datastructureId}/${activeTab.versionId}` : null

  return (
    <div className="flex h-full flex-col gap-4">
      {isDatasourceReleased && !isReadOnly && <InfoBox text={tDataModel('availableInfo')} />}
      <DatastructureEditor
        className="min-h-0"
        isReadOnly={true}
        modelSessionManager={sessionManager}
        isMultiSessionMode={true}
        placeHolder={isActiveRestricted ? RestrictedPlaceholder : DatastructureCanvasPlaceholder}
        activeSessionState={getActiveSessionState()}
        onRetry={() => void refetchActiveVersion()}
        versionInfoSectionProps={versionInfoSectionProps}
        hasBottomBar={false}
        toolbarActions={toolbarActions}
        infoPanelCustomElement={infoPanelCustomElement}
        isPropertiesPanelInitiallyCollapsed={true}
        isElementsSectionInitiallyCollapsed={true}
      />
      <DataModelImportModal
        datasourceTitle={datasourceTitle}
        open={isImportModalOpen}
        selectedVersion={selectedVersionId}
        onSelectVersion={handleSelectVersion}
        onOpenChange={() => setIsImportModalOpen(false)}
      />
    </div>
  )
}
