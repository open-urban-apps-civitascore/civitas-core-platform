'use client'

import { useQueryClient } from '@tanstack/react-query'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'

import {
  datastructureVersionQueryKey,
  useCreateDatastructureVersion,
  useGetDatastructureVersion,
  useStatusUpdateDatastructureVersion,
  useUpdateDatastructureVersion,
} from '@/app/services/api/datastructures/versions/clientRequests'
import { useMultiSessionManager } from '@/components/datastructure-editor/hooks/use-multi-session-manager'
import { hasInvalidNamesInDiagram } from '@/components/datastructure-editor/services/elementNameService'
import { rootFailureMessage } from '@/components/datastructure-editor/services/rootFailureMessage'
import { isLoadedSession } from '@/components/datastructure-editor/services/sessionService'
import type { DiagramSession, DirtyField, LoadedDiagramSession } from '@/components/datastructure-editor/types/session'
import { QUERY_PARAMS } from '@/const/searchParams'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_TYPES,
  type DatastructureStatusType,
  type DatastructureVersion,
  DatastructureVersionApiResponseSchema,
  type DatastructureVersionFormData,
  type DatastructureVersionPutData,
  type DatastructureVersionSummary,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import {
  buildSessionFromVersion,
  buildValidatedVersionModel,
  mapDatastructureVersionFormToApiData,
  parseDatastructureVersionFormData,
  sortVersionsDesc,
  versionCreationErrorMessage,
  versionLabel,
  versionStatusChangeErrorMessage,
} from '@/utils/datastructures'
import { isResourceInUseError } from '@/utils/errors'
import { replaceSearchParam } from '@/utils/searchParams'

import { type NewVersionIncrement, useExpectedVersionNumbers } from './useExpectedVersionNumbers'

interface UseDatastructureEditorInput {
  datastructure: Datastructure
  isEnabled: boolean
  isPageReadOnly: boolean
  canRelease: boolean
  isSaveLocked: boolean
}

interface SaveAllVersionsResult {
  isSaved: boolean
  hasSentRequest: boolean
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
  isNew: boolean
  versionIncrement: VersionIncrement | null
  shouldPatch: boolean
  status: DatastructureStatusType
  statusEndpoint: 'release' | 'unrelease' | null
}

interface InvalidVersionSave {
  reason: string
  isDescriptionMissing?: boolean
}

type VersionSavePreparation =
  | { isValid: true; saves: PreparedVersionSave[] }
  | ({ isValid: false; versionId: string; label: string } & InvalidVersionSave)

const CONTENT_FIELDS: DirtyField[] = ['model', 'modelName', 'description']

const metadataOf = (
  version: Pick<DatastructureVersion, 'description' | 'dataStructureVersionStatus'>,
): VersionMetadata => ({
  description: version.description ?? '',
  status: version.dataStructureVersionStatus,
})

// Index before the next version in sort order that already has a session, otherwise the end.
const insertionIndex = (sortedVersions: DatastructureVersionSummary[], index: number, sessionIds: string[]) => {
  const nextExistingId = sortedVersions.slice(index + 1).find(next => sessionIds.includes(next.id))?.id
  return nextExistingId ? sessionIds.indexOf(nextExistingId) : sessionIds.length
}

// Description and status come from the refreshed versions, unless they are still unsaved (for example after a failed save).
const mergeRefreshedMetadata = (
  previous: Record<string, VersionMetadata>,
  sortedVersions: DatastructureVersionSummary[],
  sessions: DiagramSession[],
): Record<string, VersionMetadata> => ({
  ...previous,
  ...Object.fromEntries(
    sortedVersions.map(version => {
      const saved = metadataOf(version)
      const current = previous[version.id]
      const dirtyFields = sessions.find(session => session.id === version.id)?.dirtyFields
      if (!current || !dirtyFields) return [version.id, saved]
      return [
        version.id,
        {
          description: dirtyFields.has('description') ? current.description : saved.description,
          status: dirtyFields.has('status') ? current.status : saved.status,
        },
      ]
    }),
  ),
})

const statusEndpointOf = (status: string, savedStatus: string, isDraft: boolean) => {
  if (status === savedStatus) return null
  return isDraft ? 'unrelease' : 'release'
}

export const useDatastructureEditor = (input: UseDatastructureEditorInput) => {
  const { datastructure, isEnabled, isPageReadOnly, canRelease, isSaveLocked } = input
  const tCommon = useTranslations('common')
  const tVersions = useTranslations('datastructureVersions')
  const tEditor = useTranslations('datastructureEditor')
  const queryClient = useQueryClient()
  const createVersion = useCreateDatastructureVersion()
  const updateVersion = useUpdateDatastructureVersion()
  const updateVersionStatus = useStatusUpdateDatastructureVersion()
  const sessionManager = useMultiSessionManager({ shouldStartWithoutSession: true })
  const {
    activeSessionId,
    activeSession,
    closeSession,
    createSession,
    loadSession,
    replaceSession,
    markFieldClean,
    markSessionClean,
    markSessionDirty,
    sessions,
    switchToSession,
    updateSessionName,
  } = sessionManager
  const [loadedVersions, setLoadedVersions] = useState<Record<string, DatastructureVersion>>({})
  const [savedMetadata, setSavedMetadata] = useState<Record<string, VersionMetadata>>({})
  const [metadata, setMetadata] = useState<Record<string, VersionMetadata>>({})
  const [isDraftBlockedNoticeOpen, setIsDraftBlockedNoticeOpen] = useState(false)
  const [isSavingVersions, setIsSavingVersions] = useState(false)
  const [pendingServerIds, setPendingServerIds] = useState<Set<string>>(new Set())
  // In the order the new tabs were started.
  const [newVersionIncrements, setNewVersionIncrements] = useState<NewVersionIncrement[]>([])
  // Versions whose last save failed on the missing description.
  const [missingDescriptionIds, setMissingDescriptionIds] = useState<Set<string>>(new Set())
  const isSaving = useRef(false)
  // The server id of each new tab that was saved, by its temporary id.
  const savedIds = useRef(new Map<string, string>())
  const isSaveInProgress = isSavingVersions || isSaveLocked

  const sortedVersions = useMemo(
    () => sortVersionsDesc(datastructure.dataStructureVersions),
    [datastructure.dataStructureVersions],
  )

  const summaryById = useMemo(
    () => Object.fromEntries(sortedVersions.map(version => [version.id, version])),
    [sortedVersions],
  )

  const latestSessions = useRef(sessions)
  useLayoutEffect(() => {
    latestSessions.current = sessions
  }, [sessions])
  const previousSummaryIds = useRef<Set<string> | null>(null)
  const draftLabel = tCommon('status.DRAFT')

  // Brings the sessions in line with the version list, initially and after every page refresh.
  useEffect(() => {
    const currentSessions = latestSessions.current
    const summaryIds = new Set(sortedVersions.map(version => version.id))
    const deletedIds = [...(previousSummaryIds.current ?? [])].filter(id => !summaryIds.has(id))
    previousSummaryIds.current = summaryIds

    deletedIds.forEach(id => {
      closeSession(id)
      queryClient.removeQueries({ queryKey: datastructureVersionQueryKey(datastructure.id, id) })
    })

    const sessionIds = currentSessions.map(session => session.id).filter(id => !deletedIds.includes(id))
    sortedVersions.forEach((version, index) => {
      const label = versionLabel(version.version, draftLabel)
      const session = currentSessions.find(candidate => candidate.id === version.id)
      if (session) {
        if (session.name !== label) updateSessionName(version.id, label)
        return
      }
      const position = insertionIndex(sortedVersions, index, sessionIds)
      sessionIds.splice(position, 0, version.id)
      createSession({ id: version.id, name: label, isLoaded: false, index: position, shouldActivate: false })
    })

    setPendingServerIds(previous => {
      const remaining = new Set([...previous].filter(id => !summaryIds.has(id)))
      return remaining.size === previous.size ? previous : remaining
    })

    setSavedMetadata(previous => ({
      ...previous,
      ...Object.fromEntries(sortedVersions.map(version => [version.id, metadataOf(version)])),
    }))
    setMetadata(previous => mergeRefreshedMetadata(previous, sortedVersions, currentSessions))
  }, [sortedVersions, draftLabel, datastructure.id, queryClient, createSession, closeSession, updateSessionName])

  const firstSessionId = sessions[0]?.id
  useEffect(() => {
    if (activeSessionId || !firstSessionId) return
    const requestedId = new URLSearchParams(window.location.search).get(QUERY_PARAMS.versionId)
    const hasRequestedSession = sessions.some(session => session.id === requestedId)
    switchToSession(hasRequestedSession && requestedId ? requestedId : firstSessionId)
  }, [activeSessionId, firstSessionId, sessions, switchToSession])

  // A version that the server created gets its tab only after the next page refresh.
  const [versionIdToActivate, setVersionIdToActivate] = useState<string | null>(null)
  useEffect(() => {
    if (!versionIdToActivate || !sessions.some(session => session.id === versionIdToActivate)) return
    switchToSession(versionIdToActivate)
    setVersionIdToActivate(null)
  }, [versionIdToActivate, sessions, switchToSession])

  const activateVersionWhenListed = useCallback((versionId: string) => setVersionIdToActivate(versionId), [])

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

  const isNewVersion = useCallback(
    (versionId: string) => !summaryById[versionId] && !pendingServerIds.has(versionId),
    [pendingServerIds, summaryById],
  )

  // A URL change during a save discards the refresh that follows it.
  useEffect(() => {
    if (!isEnabled || isSaveInProgress || !activeSessionId || isNewVersion(activeSessionId)) return
    replaceSearchParam(QUERY_PARAMS.versionId, activeSessionId)
  }, [isEnabled, isSaveInProgress, activeSessionId, isNewVersion])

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

  const clearMissingDescription = useCallback((versionId: string) => {
    setMissingDescriptionIds(previous => {
      if (!previous.has(versionId)) return previous
      const next = new Set(previous)
      next.delete(versionId)
      return next
    })
  }, [])

  const setDescription = useCallback(
    (versionId: string, description: string) => {
      if (isSaveInProgress || !findLoadedSession(versionId)) return
      updateMetadata(versionId, 'description', description)
      clearMissingDescription(versionId)
    },
    [clearMissingDescription, findLoadedSession, isSaveInProgress, updateMetadata],
  )

  const setStatus = useCallback(
    (versionId: string, status: DatastructureStatusType) => {
      if (isSaveInProgress || !findLoadedSession(versionId)) return
      if (status === DATASTRUCTURE_STATUS_TYPES.DRAFT && summaryById[versionId]?.inUseByReleased) {
        setIsDraftBlockedNoticeOpen(true)
        return
      }
      updateMetadata(versionId, 'status', status)
      clearMissingDescription(versionId)
    },
    [clearMissingDescription, findLoadedSession, isSaveInProgress, summaryById, updateMetadata],
  )

  const { expectedNumberById, nextVersionNumbers, isFirstVersion } = useExpectedVersionNumbers({
    sortedVersions,
    loadedVersions,
    pendingServerIds,
    newVersionIncrements,
  })

  const newVersionLabel = useCallback(
    (expectedNumber: string) => tVersions('editor.newVersionTab', { version: expectedNumber }),
    [tVersions],
  )

  useEffect(() => {
    expectedNumberById.forEach((expectedNumber, id) => {
      const session = sessions.find(candidate => candidate.id === id)
      const label = newVersionLabel(expectedNumber)
      if (session && isNewVersion(id) && session.name !== label) updateSessionName(id, label)
    })
  }, [expectedNumberById, isNewVersion, newVersionLabel, sessions, updateSessionName])

  // A standard data structure gets new versions only through an adaptation.
  const canStartEmpty = datastructure.type !== DATASTRUCTURE_TYPES.STANDARD

  const startEmptyVersion = useCallback(
    (versionIncrement: VersionIncrement) => {
      if (isSaveInProgress || !canStartEmpty) return
      const expectedNumber =
        versionIncrement === VERSION_INCREMENTS.MAJOR ? nextVersionNumbers.major : nextVersionNumbers.minor
      const id = createSession({ name: newVersionLabel(expectedNumber), index: 0, modelName: datastructure.name })
      setNewVersionIncrements(previous => [...previous, { id, versionIncrement }])
      setSavedMetadata(previous => ({ ...previous, [id]: NEW_VERSION_METADATA }))
      setMetadata(previous => ({ ...previous, [id]: NEW_VERSION_METADATA }))
      markSessionDirty(id, 'model')
    },
    [
      canStartEmpty,
      createSession,
      datastructure.name,
      isSaveInProgress,
      markSessionDirty,
      newVersionLabel,
      nextVersionNumbers,
    ],
  )

  const forgetVersionIncrement = useCallback(
    (versionId: string) => setNewVersionIncrements(previous => previous.filter(entry => entry.id !== versionId)),
    [],
  )

  const removeNewVersion = useCallback(
    (versionId: string) => {
      if (isSaveInProgress || !isNewVersion(versionId)) return
      closeSession(versionId)
      const withoutVersion = (previous: Record<string, VersionMetadata>) => {
        const { [versionId]: _removed, ...rest } = previous
        return rest
      }
      setSavedMetadata(withoutVersion)
      setMetadata(withoutVersion)
      forgetVersionIncrement(versionId)
    },
    [closeSession, forgetVersionIncrement, isNewVersion, isSaveInProgress],
  )

  const savedIdOf = useCallback((versionId: string) => savedIds.current.get(versionId) ?? versionId, [])

  const isPendingVersion = useCallback((versionId: string) => pendingServerIds.has(versionId), [pendingServerIds])

  const isVersionAvailable = useCallback(
    (versionId: string) =>
      (savedMetadata[versionId] ?? NEW_VERSION_METADATA).status === DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
    [savedMetadata],
  )

  const isStandardVersion = useCallback(
    (versionId: string) => !!summaryById[versionId] && datastructure.type === DATASTRUCTURE_TYPES.STANDARD,
    [datastructure.type, summaryById],
  )

  const isModelReadOnly = useCallback(
    (versionId: string) =>
      isPageReadOnly || isSaveInProgress || isStandardVersion(versionId) || isVersionAvailable(versionId),
    [isPageReadOnly, isStandardVersion, isVersionAvailable, isSaveInProgress],
  )

  const isStatusReadOnly = useCallback(
    (versionId: string) =>
      isPageReadOnly ||
      isSaveInProgress ||
      isStandardVersion(versionId) ||
      (isVersionAvailable(versionId) && !canRelease),
    [canRelease, isPageReadOnly, isStandardVersion, isVersionAvailable, isSaveInProgress],
  )

  const closeDraftBlockedNotice = useCallback(() => setIsDraftBlockedNoticeOpen(false), [])

  const getVersionFormData = useCallback(
    (versionId: string): DatastructureVersionFormData | null => {
      const session = findLoadedSession(versionId)
      if (!session) return null
      const { description, status } = getVersionMetadata(versionId)
      return {
        id: isNewVersion(versionId) ? '' : versionId,
        version: summaryById[versionId]?.version ?? loadedVersions[versionId]?.version ?? '',
        description,
        dataStructureVersionStatus: status,
        modelName: session.diagram.name || null,
        nodes: session.diagram.nodes,
        edges: session.diagram.edges,
      }
    },
    [findLoadedSession, getVersionMetadata, isNewVersion, loadedVersions, summaryById],
  )

  const prepareSave = (session: LoadedDiagramSession): PreparedVersionSave | InvalidVersionSave => {
    const values = getVersionFormData(session.id)
    if (!values) return { reason: tCommon('errors.unexpectedError') }
    const { status } = getVersionMetadata(session.id)
    const isDraft = status === DATASTRUCTURE_STATUS_TYPES.DRAFT
    const parsed = parseDatastructureVersionFormData(values, isDraft)
    if (!parsed.success) {
      const isDescriptionMissing = parsed.error.issues.some(issue => issue.path[0] === 'description')
      return { reason: tCommon('errors.formInvalid'), isDescriptionMissing }
    }
    const shouldPatch = CONTENT_FIELDS.some(field => session.dirtyFields.has(field))
    if (shouldPatch && isVersionAvailable(session.id)) return { reason: tVersions('messages.isAvailableModelHint') }
    const isUnreleasing = isVersionAvailable(session.id) && isDraft
    if (!isUnreleasing && hasInvalidNamesInDiagram(session.diagram.nodes)) {
      return { reason: tEditor('nameValidation.invalidNames') }
    }
    const diagram = session.diagram.nodes.length > 0 ? session.diagram : null
    const builtModel = buildValidatedVersionModel(diagram)
    if (!builtModel.success) {
      return {
        reason:
          builtModel.reason === 'export'
            ? rootFailureMessage(tEditor, builtModel.failure)
            : tCommon('errors.unexpectedError'),
      }
    }
    const savedStatus = (savedMetadata[session.id] ?? NEW_VERSION_METADATA).status
    const isNew = isNewVersion(session.id)
    const newVersionIncrement = newVersionIncrements.find(entry => entry.id === session.id)
    return {
      versionId: session.id,
      label: session.name,
      payload: mapDatastructureVersionFormToApiData(
        parsed.data,
        diagram,
        builtModel.model,
        builtModel.styles,
        loadedVersions[session.id]?.importedStructureUrns ?? [],
      ),
      isNew,
      versionIncrement: isNew ? (newVersionIncrement?.versionIncrement ?? null) : null,
      shouldPatch,
      status,
      statusEndpoint: statusEndpointOf(status, savedStatus, isDraft),
    }
  }

  const creationOrderOf = (versionId: string) => newVersionIncrements.findIndex(entry => entry.id === versionId)

  // Saved versions first, then new tabs oldest first.
  const sessionsInSaveOrder = (): LoadedDiagramSession[] => {
    const loadedSessions = sessions.filter(isLoadedSession)
    const dirtySessions = loadedSessions.filter(session => session.isDirty)
    const savedSessions = dirtySessions.filter(session => !isNewVersion(session.id))
    const newSessions = dirtySessions.filter(session => isNewVersion(session.id))
    newSessions.sort((first, second) => creationOrderOf(first.id) - creationOrderOf(second.id))
    return [...savedSessions, ...newSessions]
  }

  const prepareVersionSaves = (): VersionSavePreparation => {
    const saves: PreparedVersionSave[] = []
    for (const session of sessionsInSaveOrder()) {
      const prepared = prepareSave(session)
      if ('reason' in prepared) return { isValid: false, versionId: session.id, label: session.name, ...prepared }
      saves.push(prepared)
    }
    return { isValid: true, saves }
  }

  const rememberSavedVersion = (version: DatastructureVersion) => {
    queryClient.setQueryData(datastructureVersionQueryKey(datastructure.id, version.id), { data: version })
    setSavedMetadata(previous => ({ ...previous, [version.id]: metadataOf(version) }))
    setMetadata(previous => ({ ...previous, [version.id]: metadataOf(version) }))
    setLoadedVersions(previous => ({ ...previous, [version.id]: version }))
  }

  const labelOf = (version: DatastructureVersion) => versionLabel(version.version, draftLabel)

  const savedSessionOf = (version: DatastructureVersion) => ({
    ...buildSessionFromVersion(version, version.id),
    name: labelOf(version),
  })

  const applySavedVersion = (version: DatastructureVersion) => {
    rememberSavedVersion(version)
    loadSession(savedSessionOf(version))
  }

  const applyCreatedVersion = (temporaryId: string, version: DatastructureVersion) => {
    savedIds.current.set(temporaryId, version.id)
    rememberSavedVersion(version)
    replaceSession(temporaryId, savedSessionOf(version))
    forgetVersionIncrement(temporaryId)
    setPendingServerIds(previous => new Set(previous).add(version.id))
  }

  const keepStatusUnsaved = (versionId: string, status: DatastructureStatusType) => {
    setMetadata(previous => ({
      ...previous,
      [versionId]: { ...(previous[versionId] ?? NEW_VERSION_METADATA), status },
    }))
    markSessionDirty(versionId, 'status')
  }

  const showSaveError = (label: string, reason: string) =>
    toast.error(tVersions('errors.versionNotSaved', { version: label, reason }))

  // Returns the id and label the version is saved under, or null when the request failed.
  const saveContent = async (save: PreparedVersionSave): Promise<{ id: string; label: string } | null> => {
    const { versionId, label, payload, isNew, versionIncrement, shouldPatch } = save
    const versionsEndpoint = `/datastructures/${datastructure.id}/versions`
    // eslint-disable-next-line unused-imports/no-unused-vars
    const { id, ...data } = payload
    try {
      if (isNew) {
        if (!versionIncrement) {
          showSaveError(label, tCommon('errors.unexpectedError'))
          return null
        }
        const response = await createVersion.mutateAsync({
          data: { ...data, versionIncrement },
          endpoint: versionsEndpoint,
        })
        applyCreatedVersion(versionId, response.data)
        return { id: response.data.id, label: labelOf(response.data) }
      }
      if (!shouldPatch) return { id: versionId, label }
      const response = await updateVersion.mutateAsync({ data, endpoint: `${versionsEndpoint}/${versionId}` })
      applySavedVersion(response.data)
      return { id: versionId, label: labelOf(response.data) }
    } catch (error) {
      if (isNew) {
        showSaveError(label, versionCreationErrorMessage(error, tVersions))
      } else if (isResourceInUseError(error)) {
        showSaveError(label, tVersions('errors.inUseError'))
      } else {
        showSaveError(label, tCommon('errors.updateError', { item: tCommon('items.datastructureVersion') }))
      }
      return null
    }
  }

  const saveVersion = async (save: PreparedVersionSave) => {
    const { versionId, isNew, shouldPatch, status, statusEndpoint } = save
    const saved = await saveContent(save)
    if (!saved) return false
    if (!statusEndpoint) {
      if (!isNew && !shouldPatch) markSessionClean(versionId)
      return true
    }
    try {
      const response = await updateVersionStatus.mutateAsync({
        data: undefined,
        endpoint: `/datastructures/${datastructure.id}/versions/${saved.id}/${statusEndpoint}`,
      })
      applySavedVersion(response.data)
      return true
    } catch (error) {
      showSaveError(saved.label, versionStatusChangeErrorMessage(error, tVersions, tCommon))
      keepStatusUnsaved(saved.id, status)
      return false
    }
  }

  const reportInvalidVersion = (preparation: Extract<VersionSavePreparation, { isValid: false }>) => {
    toast.error(tVersions('errors.versionNotSaved', { version: preparation.label, reason: preparation.reason }))
    if (preparation.isDescriptionMissing) {
      setMissingDescriptionIds(previous => new Set(previous).add(preparation.versionId))
    }
    switchToSession(preparation.versionId)
  }

  // Shows the reason of the first invalid version. Sends no request.
  const validateVersions = (): boolean => {
    const preparation = prepareVersionSaves()
    if (!preparation.isValid) reportInvalidVersion(preparation)
    return preparation.isValid
  }

  const saveAllVersions = async (): Promise<SaveAllVersionsResult> => {
    if (isSaving.current) return { isSaved: false, hasSentRequest: false }
    const preparation = prepareVersionSaves()
    if (!preparation.isValid) {
      reportInvalidVersion(preparation)
      return { isSaved: false, hasSentRequest: false }
    }
    if (preparation.saves.length === 0) return { isSaved: true, hasSentRequest: false }

    isSaving.current = true
    setIsSavingVersions(true)
    try {
      let isEverySaveSuccessful = true
      for (const save of preparation.saves) {
        const isSaved = await saveVersion(save)
        isEverySaveSuccessful = isEverySaveSuccessful && isSaved
      }
      if (isEverySaveSuccessful) toast.success(tVersions('messages.versionsSaved'))
      return { isSaved: isEverySaveSuccessful, hasSentRequest: true }
    } finally {
      isSaving.current = false
      setIsSavingVersions(false)
    }
  }

  // Discards all unsaved changes and puts back the version as it was last loaded or saved.
  const resetAllVersions = () => {
    for (const session of sessions) {
      const loadedVersion = loadedVersions[session.id]
      if (isNewVersion(session.id)) {
        closeSession(session.id)
      } else if (session.isDirty && loadedVersion) {
        loadSession({ ...buildSessionFromVersion(loadedVersion, session.id), name: session.name })
      }
    }
    setNewVersionIncrements([])
    setMetadata(savedMetadata)
    setMissingDescriptionIds(new Set())
  }

  const getDescriptionError = (versionId: string): string | undefined =>
    missingDescriptionIds.has(versionId) ? tCommon('errors.descriptionRequired') : undefined

  return {
    sessionManager,
    canStartEmpty,
    nextVersionNumbers,
    isFirstVersion,
    isStandardVersion,
    selectVersion: switchToSession,
    activateVersionWhenListed,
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
    removeNewVersion,
    isPendingVersion,
    savedIdOf,
    hasUnsavedVersions: sessions.some(session => session.isDirty),
    getVersionFormData,
    isDraftBlockedNoticeOpen,
    closeDraftBlockedNotice,
    isVersionAvailable,
    isModelReadOnly,
    isStatusReadOnly,
    validateVersions,
    saveAllVersions,
    resetAllVersions,
    getDescriptionError,
    isSavingVersions,
    isSaveInProgress,
  }
}
