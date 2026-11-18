'use client'

import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useMemo, useState } from 'react'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { useMultiSessionManager } from '@/components/datastructure-editor/hooks/use-multi-session-manager'
import { createEmptySession, isLoadedSession } from '@/components/datastructure-editor/services/sessionService'
import type { UnloadedDiagramSession } from '@/components/datastructure-editor/types/session'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_VERSION_SOURCE,
  type DatastructureStatusType,
  type DatastructureVersion,
  DatastructureVersionApiResponseSchema,
  type DatastructureVersionFormData,
  type DatastructureVersionSummary,
} from '@/types/datastructures'
import { buildSessionFromVersion, sortVersionsDesc, versionLabel } from '@/utils/datastructures'

interface UseDatastructureEditorInput {
  datastructure: Datastructure
  isEnabled: boolean
  isPageReadOnly: boolean
  canRelease: boolean
}

interface VersionMetadata {
  description: string
  status: DatastructureStatusType
}

const NEW_VERSION_METADATA: VersionMetadata = { description: '', status: DATASTRUCTURE_STATUS_TYPES.DRAFT }

const metadataOf = (version: DatastructureVersionSummary): VersionMetadata => ({
  description: version.description ?? '',
  status: version.dataStructureVersionStatus,
})

const createUnloadedSession = (version: DatastructureVersionSummary, label: string): UnloadedDiagramSession => ({
  id: version.id,
  name: label,
  isLoaded: false,
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(version.modifiedAt),
  created: new Date(version.createdAt),
})

export const useDatastructureEditor = (input: UseDatastructureEditorInput) => {
  const { datastructure, isEnabled, isPageReadOnly, canRelease } = input
  const tCommon = useTranslations('common')
  const sessionManager = useMultiSessionManager({ shouldStartWithoutSession: true })
  const {
    activeSessionId,
    activeSession,
    addSession,
    loadSession,
    markFieldClean,
    markSessionDirty,
    sessions,
    switchToSession,
  } = sessionManager
  const [loadedVersions, setLoadedVersions] = useState<Record<string, DatastructureVersion>>({})
  const [savedMetadata, setSavedMetadata] = useState<Record<string, VersionMetadata>>({})
  const [metadata, setMetadata] = useState<Record<string, VersionMetadata>>({})
  const [isDraftBlockedNoticeOpen, setIsDraftBlockedNoticeOpen] = useState(false)

  const sortedVersions = useMemo(
    () => sortVersionsDesc(datastructure.dataStructureVersions),
    [datastructure.dataStructureVersions],
  )

  const summaryById = useMemo(
    () => Object.fromEntries(sortedVersions.map(version => [version.id, version])),
    [sortedVersions],
  )

  useEffect(() => {
    sortedVersions.forEach((version, index) => {
      addSession(createUnloadedSession(version, versionLabel(version.version, tCommon('status.DRAFT'))), { index })
    })
    const addMissingMetadata = (previous: Record<string, VersionMetadata>) => ({
      ...Object.fromEntries(sortedVersions.map(version => [version.id, metadataOf(version)])),
      ...previous,
    })
    setSavedMetadata(addMissingMetadata)
    setMetadata(addMissingMetadata)
  }, [sortedVersions, addSession, tCommon])

  const firstSessionId = sessions[0]?.id
  useEffect(() => {
    if (!activeSessionId && firstSessionId) switchToSession(firstSessionId)
  }, [activeSessionId, firstSessionId, switchToSession])

  const isActiveSessionReady = activeSession?.isLoaded === true
  const query = useGetDatastructureVersion({
    datastructureId: datastructure.id,
    versionId: activeSessionId ?? '',
    isEnabled: isEnabled && !!activeSessionId && activeSession?.isLoaded === false,
  })

  // After a tab switch the query returns the previous version as placeholder until the new one is loaded.
  const activeResponse =
    !query.isPlaceholderData && query.data?.data.id === activeSessionId ? query.data.data : undefined
  const parsedActiveVersion = useMemo(
    () => (activeResponse ? DatastructureVersionApiResponseSchema.safeParse(activeResponse) : undefined),
    [activeResponse],
  )
  // A retry keeps the invalid response until the new one arrives.
  const isActiveVersionInvalid = parsedActiveVersion?.success === false && !query.isFetching

  useEffect(() => {
    if (!parsedActiveVersion || !activeSession || activeSession.isLoaded) return
    if (!parsedActiveVersion.success) {
      console.error('The data structure version does not match the schema', parsedActiveVersion.error)
      return
    }
    const version = parsedActiveVersion.data
    loadSession({ ...buildSessionFromVersion(version, version.id), name: activeSession.name })
    setLoadedVersions(previous => ({ ...previous, [version.id]: version }))
  }, [parsedActiveVersion, activeSession, loadSession])

  const hasActiveVersionError = query.isError || isActiveVersionInvalid

  const isNewVersion = useCallback((versionId: string) => !summaryById[versionId], [summaryById])

  const getVersionMetadata = useCallback((versionId: string) => metadata[versionId] ?? NEW_VERSION_METADATA, [metadata])

  const findLoadedSession = useCallback(
    (versionId: string) => {
      const session = sessions.find(candidate => candidate.id === versionId)
      return session && isLoadedSession(session) ? session : null
    },
    [sessions],
  )

  const updateMetadata = useCallback(
    <TField extends keyof VersionMetadata>(versionId: string, field: TField, value: VersionMetadata[TField]) => {
      setMetadata(previous => ({
        ...previous,
        [versionId]: { ...(previous[versionId] ?? NEW_VERSION_METADATA), [field]: value },
      }))
      const savedValue = (savedMetadata[versionId] ?? NEW_VERSION_METADATA)[field]
      if (value === savedValue) {
        markFieldClean(versionId, field)
      } else {
        markSessionDirty(versionId, field)
      }
    },
    [savedMetadata, markFieldClean, markSessionDirty],
  )

  const setDescription = useCallback(
    (versionId: string, description: string) => {
      if (!findLoadedSession(versionId)) return
      updateMetadata(versionId, 'description', description)
    },
    [findLoadedSession, updateMetadata],
  )

  const setStatus = useCallback(
    (versionId: string, status: DatastructureStatusType) => {
      if (!findLoadedSession(versionId)) return
      if (status === DATASTRUCTURE_STATUS_TYPES.DRAFT && summaryById[versionId]?.inUseByReleased) {
        setIsDraftBlockedNoticeOpen(true)
        return
      }
      updateMetadata(versionId, 'status', status)
    },
    [findLoadedSession, summaryById, updateMetadata],
  )

  const startEmptyVersion = useCallback(() => {
    const session = createEmptySession(tCommon('status.DRAFT'))
    addSession(session, { index: 0, shouldActivate: true })
    setSavedMetadata(previous => ({ ...previous, [session.id]: NEW_VERSION_METADATA }))
    setMetadata(previous => ({ ...previous, [session.id]: NEW_VERSION_METADATA }))
    markSessionDirty(session.id, 'model')
  }, [addSession, markSessionDirty, tCommon])

  const isSavedAvailable = useCallback(
    (versionId: string) =>
      (savedMetadata[versionId] ?? NEW_VERSION_METADATA).status === DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
    [savedMetadata],
  )

  const isModelReadOnly = useCallback(
    (versionId: string) => isPageReadOnly || isSavedAvailable(versionId),
    [isPageReadOnly, isSavedAvailable],
  )

  const isStatusReadOnly = useCallback(
    (versionId: string) => isPageReadOnly || (isSavedAvailable(versionId) && !canRelease),
    [canRelease, isPageReadOnly, isSavedAvailable],
  )

  const closeDraftBlockedNotice = useCallback(() => setIsDraftBlockedNoticeOpen(false), [])

  const getVersionFormData = useCallback(
    (versionId: string): DatastructureVersionFormData | null => {
      const session = findLoadedSession(versionId)
      if (!session) return null
      const { description, status } = getVersionMetadata(versionId)
      return {
        id: isNewVersion(versionId) ? '' : versionId,
        version: summaryById[versionId]?.version ?? '',
        description,
        dataStructureVersionStatus: status,
        dataStructureVersionSource: DATASTRUCTURE_VERSION_SOURCE.OWN,
        modelName: session.diagram.name || null,
        nodes: session.diagram.nodes,
        edges: session.diagram.edges,
      }
    },
    [findLoadedSession, getVersionMetadata, isNewVersion, summaryById],
  )

  return {
    sessionManager,
    selectVersion: switchToSession,
    isActiveSessionReady,
    isActiveVersionLoading: !!activeSession && !isActiveSessionReady && !hasActiveVersionError,
    hasActiveVersionError,
    retryActiveVersion: query.refetch,
    loadedVersions,
    isNewVersion,
    getVersionMetadata,
    setDescription,
    setStatus,
    startEmptyVersion,
    hasUnsavedVersions: sessions.some(session => session.isDirty),
    getVersionFormData,
    isDraftBlockedNoticeOpen,
    closeDraftBlockedNotice,
    isModelReadOnly,
    isStatusReadOnly,
  }
}
