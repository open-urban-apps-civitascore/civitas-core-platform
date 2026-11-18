'use client'

import { useTranslations } from 'next-intl'
import { useEffect, useMemo, useState } from 'react'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { useMultiSessionManager } from '@/components/datastructure-editor/hooks/use-multi-session-manager'
import type { UnloadedDiagramSession } from '@/components/datastructure-editor/types/session'
import {
  type Datastructure,
  type DatastructureVersion,
  DatastructureVersionApiResponseSchema,
  type DatastructureVersionSummary,
} from '@/types/datastructures'
import { buildSessionFromVersion, sortVersionsDesc } from '@/utils/datastructures'

interface UseDatastructureEditorInput {
  datastructure: Datastructure
  isEnabled: boolean
}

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
  const { datastructure, isEnabled } = input
  const tCommon = useTranslations('common')
  const sessionManager = useMultiSessionManager({ shouldStartWithoutSession: true })
  const { activeSessionId, activeSession, addSession, loadSession, sessions, switchToSession } = sessionManager
  const [loadedVersions, setLoadedVersions] = useState<Record<string, DatastructureVersion>>({})

  const sortedVersions = useMemo(
    () => sortVersionsDesc(datastructure.dataStructureVersions),
    [datastructure.dataStructureVersions],
  )

  useEffect(() => {
    sortedVersions.forEach((version, index) => {
      const label = version.version ? `Version ${version.version}` : tCommon('status.DRAFT')
      addSession(createUnloadedSession(version, label), { index })
    })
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
  const isActiveVersionInvalid = parsedActiveVersion?.success === false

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

  return {
    sessionManager,
    selectVersion: switchToSession,
    isActiveSessionReady,
    isActiveVersionLoading: !!activeSession && !isActiveSessionReady && !hasActiveVersionError,
    hasActiveVersionError,
    retryActiveVersion: query.refetch,
    loadedVersions,
  }
}
