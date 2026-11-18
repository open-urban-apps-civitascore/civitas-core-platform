'use client'

import { useQueryClient } from '@tanstack/react-query'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'

import {
  useGetDatastructureVersion,
  useStatusUpdateDatastructureVersion,
  useUpdateDatastructureVersion,
} from '@/app/services/api/datastructures/versions/clientRequests'
import { useMultiSessionManager } from '@/components/datastructure-editor/hooks/use-multi-session-manager'
import { hasInvalidNamesInDiagram } from '@/components/datastructure-editor/services/elementNameService'
import { rootFailureMessage } from '@/components/datastructure-editor/services/rootFailureMessage'
import { createEmptySession, isLoadedSession } from '@/components/datastructure-editor/services/sessionService'
import type {
  DirtyField,
  LoadedDiagramSession,
  UnloadedDiagramSession,
} from '@/components/datastructure-editor/types/session'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_VERSION_SOURCE,
  type DatastructureStatusType,
  type DatastructureVersion,
  DatastructureVersionApiResponseSchema,
  type DatastructureVersionFormData,
  type DatastructureVersionPutData,
  type DatastructureVersionSummary,
} from '@/types/datastructures'
import {
  buildSessionFromVersion,
  buildValidatedVersionModel,
  mapDatastructureVersionFormToApiData,
  parseDatastructureVersionFormData,
  sortVersionsDesc,
  versionLabel,
  versionStatusChangeErrorMessage,
} from '@/utils/datastructures'
import { isResourceInUseError } from '@/utils/errors'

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

interface PreparedVersionSave {
  versionId: string
  label: string
  payload: DatastructureVersionPutData
  shouldPatch: boolean
  status: DatastructureStatusType
  statusEndpoint: 'release' | 'unrelease' | null
}

type VersionSavePreparation =
  { isValid: true; saves: PreparedVersionSave[] } | { isValid: false; versionId: string; label: string; reason: string }

const CONTENT_FIELDS: DirtyField[] = ['model', 'modelName', 'description']

const metadataOf = (
  version: Pick<DatastructureVersion, 'description' | 'dataStructureVersionStatus'>,
): VersionMetadata => ({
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
  const tVersions = useTranslations('datastructureVersions')
  const tEditor = useTranslations('datastructureEditor')
  const queryClient = useQueryClient()
  const updateVersion = useUpdateDatastructureVersion()
  const updateVersionStatus = useStatusUpdateDatastructureVersion()
  const sessionManager = useMultiSessionManager({ shouldStartWithoutSession: true })
  const {
    activeSessionId,
    activeSession,
    addSession,
    loadSession,
    markFieldClean,
    markSessionClean,
    markSessionDirty,
    sessions,
    switchToSession,
  } = sessionManager
  const [loadedVersions, setLoadedVersions] = useState<Record<string, DatastructureVersion>>({})
  const [savedMetadata, setSavedMetadata] = useState<Record<string, VersionMetadata>>({})
  const [metadata, setMetadata] = useState<Record<string, VersionMetadata>>({})
  const [isDraftBlockedNoticeOpen, setIsDraftBlockedNoticeOpen] = useState(false)
  const [isSavingVersions, setIsSavingVersions] = useState(false)
  const isSaving = useRef(false)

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
    (versionId: string) => isPageReadOnly || isSavingVersions || isSavedAvailable(versionId),
    [isPageReadOnly, isSavedAvailable, isSavingVersions],
  )

  const isStatusReadOnly = useCallback(
    (versionId: string) => isPageReadOnly || isSavingVersions || (isSavedAvailable(versionId) && !canRelease),
    [canRelease, isPageReadOnly, isSavedAvailable, isSavingVersions],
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

  const prepareSave = (session: LoadedDiagramSession): PreparedVersionSave | { reason: string } => {
    const values = getVersionFormData(session.id)
    if (!values) return { reason: tCommon('errors.unexpectedError') }
    const { status } = getVersionMetadata(session.id)
    const isDraft = status === DATASTRUCTURE_STATUS_TYPES.DRAFT
    const parsed = parseDatastructureVersionFormData(values, isDraft)
    if (!parsed.success) return { reason: tCommon('errors.formInvalid') }
    const shouldPatch = CONTENT_FIELDS.some(field => session.dirtyFields.has(field))
    if (shouldPatch && isSavedAvailable(session.id)) return { reason: tVersions('messages.isAvailableModelHint') }
    const isUnreleasing = isSavedAvailable(session.id) && isDraft
    if (!isUnreleasing && hasInvalidNamesInDiagram(session.diagram.nodes)) {
      return { reason: tEditor('nameValidation.invalidNames') }
    }
    const styles = session.diagram.nodes.length > 0 ? session.diagram : null
    const builtModel = buildValidatedVersionModel(styles)
    if (!builtModel.success) {
      return {
        reason:
          builtModel.reason === 'export'
            ? rootFailureMessage(tEditor, builtModel.failure)
            : tCommon('errors.unexpectedError'),
      }
    }
    const savedStatus = (savedMetadata[session.id] ?? NEW_VERSION_METADATA).status
    return {
      versionId: session.id,
      label: session.name,
      payload: mapDatastructureVersionFormToApiData(
        parsed.data,
        styles,
        builtModel.model,
        loadedVersions[session.id]?.importedStructureUrns ?? [],
      ),
      shouldPatch,
      status,
      statusEndpoint: status === savedStatus ? null : isDraft ? 'unrelease' : 'release',
    }
  }

  const prepareVersionSaves = (): VersionSavePreparation => {
    const saves: PreparedVersionSave[] = []
    for (const session of sessions) {
      if (!isLoadedSession(session) || !session.isDirty || isNewVersion(session.id)) continue
      const prepared = prepareSave(session)
      if ('reason' in prepared) {
        return { isValid: false, versionId: session.id, label: session.name, reason: prepared.reason }
      }
      saves.push(prepared)
    }
    return { isValid: true, saves }
  }

  const applySavedVersion = (version: DatastructureVersion) => {
    queryClient.setQueryData([`datastructures/${datastructure.id}/versions`, version.id], { data: version })
    loadSession({
      ...buildSessionFromVersion(version, version.id),
      name: versionLabel(version.version, tCommon('status.DRAFT')),
    })
    setSavedMetadata(previous => ({ ...previous, [version.id]: metadataOf(version) }))
    setMetadata(previous => ({ ...previous, [version.id]: metadataOf(version) }))
    setLoadedVersions(previous => ({ ...previous, [version.id]: version }))
  }

  const keepStatusUnsaved = (versionId: string, status: DatastructureStatusType) => {
    setMetadata(previous => ({
      ...previous,
      [versionId]: { ...(previous[versionId] ?? NEW_VERSION_METADATA), status },
    }))
    markSessionDirty(versionId, 'status')
  }

  const saveVersion = async (save: PreparedVersionSave) => {
    const { versionId, label, payload, shouldPatch, status, statusEndpoint } = save
    const endpoint = `/datastructures/${datastructure.id}/versions/${versionId}`
    const showError = (reason: string) => toast.error(tVersions('errors.versionNotSaved', { version: label, reason }))
    if (shouldPatch) {
      // eslint-disable-next-line unused-imports/no-unused-vars
      const { id, ...data } = payload
      try {
        const response = await updateVersion.mutateAsync({ data, endpoint })
        applySavedVersion(response.data)
      } catch (error) {
        showError(
          isResourceInUseError(error)
            ? tVersions('errors.inUseError')
            : tCommon('errors.updateError', { item: tCommon('items.datastructureVersion') }),
        )
        return false
      }
    }
    if (statusEndpoint) {
      try {
        const response = await updateVersionStatus.mutateAsync({
          data: undefined,
          endpoint: `${endpoint}/${statusEndpoint}`,
        })
        applySavedVersion(response.data)
      } catch (error) {
        showError(versionStatusChangeErrorMessage(error, tVersions, tCommon))
        keepStatusUnsaved(versionId, status)
        return false
      }
    }
    if (!shouldPatch && !statusEndpoint) markSessionClean(versionId)
    return true
  }

  const saveAllVersions = async (): Promise<boolean> => {
    if (isSaving.current) return false
    const preparation = prepareVersionSaves()
    if (!preparation.isValid) {
      toast.error(tVersions('errors.versionNotSaved', { version: preparation.label, reason: preparation.reason }))
      switchToSession(preparation.versionId)
      return false
    }
    if (preparation.saves.length === 0) return true

    isSaving.current = true
    setIsSavingVersions(true)
    try {
      let isEverySaveSuccessful = true
      for (const save of preparation.saves) {
        const isSaved = await saveVersion(save)
        isEverySaveSuccessful = isEverySaveSuccessful && isSaved
      }
      if (isEverySaveSuccessful) toast.success(tVersions('messages.versionsSaved'))
      return isEverySaveSuccessful
    } finally {
      isSaving.current = false
      setIsSavingVersions(false)
    }
  }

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
    saveAllVersions,
    isSavingVersions,
  }
}
