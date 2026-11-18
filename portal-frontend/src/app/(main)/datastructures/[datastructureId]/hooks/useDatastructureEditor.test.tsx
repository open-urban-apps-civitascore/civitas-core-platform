import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { apiRequest } from '@/app/services/api/request/apiRequest'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_VERSION_SOURCE,
  type DatastructureVersion,
  type DatastructureVersionSummary,
} from '@/types/datastructures'

import { useDatastructureEditor } from './useDatastructureEditor'

const translate = (key: string) => key

vi.mock('next-intl', () => ({
  useTranslations: () => translate,
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

const DATASTRUCTURE_ID = 'ds-1'

const summaryOf = (
  id: string,
  version: string | null,
  createdAt = '2026-01-01T00:00:00Z',
): DatastructureVersionSummary => ({
  id,
  version,
  description: null,
  dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
  dataStructureVersionSource: DATASTRUCTURE_VERSION_SOURCE.OWN,
  createdAt,
  modifiedAt: createdAt,
  dataStructureId: DATASTRUCTURE_ID,
})

const versionOf = (id: string, modelName: string): DatastructureVersion => ({
  id,
  version: null,
  description: null,
  dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
  dataStructureVersionSource: DATASTRUCTURE_VERSION_SOURCE.OWN,
  modelName,
  model: null,
  styles: diagram(modelName, [cls(`${id}-class`, `${modelName}Class`, [])], []),
  dataStructure: { id: DATASTRUCTURE_ID, name: 'School' },
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
})

const datastructureOf = (versions: DatastructureVersionSummary[]): Datastructure => ({
  id: DATASTRUCTURE_ID,
  name: 'School',
  description: null,
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureVersions: versions,
})

const twoVersions = datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')])

type PendingResponse = { resolve: (version: DatastructureVersion) => void; reject: (error: Error) => void }

const pendingResponses: Record<string, PendingResponse[]> = {}

const requestedVersionIds = () => vi.mocked(apiRequest).mock.calls.map(([{ endpoint }]) => endpoint.split('/').at(-1))

const respond = async (versionId: string, version = versionOf(versionId, `Model ${versionId}`)) => {
  await waitFor(() => expect(pendingResponses[versionId]?.length).toBeGreaterThan(0))
  await act(async () => pendingResponses[versionId].shift()!.resolve(version))
}

const fail = async (versionId: string) => {
  await waitFor(() => expect(pendingResponses[versionId]?.length).toBeGreaterThan(0))
  await act(async () => pendingResponses[versionId].shift()!.reject(new Error('request failed')))
}

interface RenderOptions {
  isEnabled?: boolean
  isPageReadOnly?: boolean
  canRelease?: boolean
}

const renderEditorHook = (datastructure: Datastructure, options: RenderOptions = {}) => {
  const { isEnabled = true, isPageReadOnly = false, canRelease = true } = options
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  )
  return renderHook(props => useDatastructureEditor({ ...props, datastructure, isPageReadOnly, canRelease }), {
    wrapper,
    initialProps: { isEnabled },
  })
}

describe('useDatastructureEditor', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  beforeEach(() => {
    vi.clearAllMocks()
    for (const versionId of Object.keys(pendingResponses)) delete pendingResponses[versionId]
    vi.mocked(apiRequest).mockImplementation(({ endpoint }) => {
      const versionId = endpoint.split('/').at(-1)!
      return new Promise((resolve, reject) => {
        pendingResponses[versionId] = [
          ...(pendingResponses[versionId] ?? []),
          { resolve: version => resolve({ data: version }), reject },
        ]
      })
    })
  })

  it('creates one unloaded session per version, sorted by version number with the unnumbered first', async () => {
    const { result } = renderEditorHook(
      datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('draft', null), summaryOf('v10', '10.0.0')]),
      { isEnabled: false },
    )

    await waitFor(() => expect(result.current.sessionManager.sessions).toHaveLength(3))
    expect(result.current.sessionManager.sessions.map(({ id, name, isLoaded }) => ({ id, name, isLoaded }))).toEqual([
      { id: 'draft', name: 'status.DRAFT', isLoaded: false },
      { id: 'v10', name: 'Version 10.0.0', isLoaded: false },
      { id: 'v1', name: 'Version 1.0.0', isLoaded: false },
    ])
    expect(result.current.sessionManager.activeSessionId).toBe('draft')
  })

  it('loads nothing while it is not enabled', async () => {
    const { result } = renderEditorHook(twoVersions, { isEnabled: false })

    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
    expect(apiRequest).not.toHaveBeenCalled()
    expect(result.current.isActiveVersionLoading).toBe(true)
  })

  it('loads only the active session, keeps its position and label, and leaves it clean', async () => {
    const { result } = renderEditorHook(twoVersions)

    await respond('v2')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    expect(requestedVersionIds()).toEqual(['v2'])
    const [loaded, unloaded] = result.current.sessionManager.sessions
    expect(loaded).toMatchObject({ id: 'v2', name: 'Version 2.0.0', isLoaded: true, isDirty: false })
    expect(loaded.isLoaded && loaded.diagram.name).toBe('Model v2')
    expect(unloaded).toMatchObject({ id: 'v1', isLoaded: false })
    expect(result.current.isActiveVersionLoading).toBe(false)
    expect(result.current.loadedVersions.v2.modelName).toBe('Model v2')
  })

  it('switches at once to an unloaded session and ignores the previous version kept as placeholder', async () => {
    const { result } = renderEditorHook(twoVersions)
    await respond('v2')
    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    const previousSession = result.current.sessionManager.sessions[0]

    act(() => result.current.selectVersion('v1'))

    expect(result.current.sessionManager.activeSessionId).toBe('v1')
    expect(result.current.isActiveVersionLoading).toBe(true)
    expect(result.current.isActiveSessionReady).toBe(false)
    expect(result.current.sessionManager.getLoadedActiveSession()).toBeNull()
    expect(result.current.sessionManager.sessions[0]).toBe(previousSession)

    await respond('v1')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    const active = result.current.sessionManager.getLoadedActiveSession()
    expect(active?.id).toBe('v1')
    expect(active?.diagram.name).toBe('Model v1')
  })

  it('keeps the changes of a loaded session over a tab switch and does not load it again', async () => {
    const { result } = renderEditorHook(twoVersions)
    await respond('v2')
    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    const changedDiagram = diagram('Changed', [], [])
    act(() => result.current.sessionManager.updateSessionDiagram('v2', changedDiagram))

    act(() => result.current.selectVersion('v1'))
    await respond('v1')
    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    act(() => result.current.selectVersion('v2'))

    expect(result.current.isActiveSessionReady).toBe(true)
    expect(result.current.sessionManager.getLoadedActiveSession()?.diagram).toBe(changedDiagram)
    expect(requestedVersionIds()).toEqual(['v2', 'v1'])
  })

  it('reports a failed load and loads again on retry', async () => {
    const { result } = renderEditorHook(twoVersions)

    await fail('v2')

    await waitFor(() => expect(result.current.hasActiveVersionError).toBe(true))
    expect(result.current.isActiveVersionLoading).toBe(false)

    act(() => {
      void result.current.retryActiveVersion()
    })
    await respond('v2')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    expect(result.current.hasActiveVersionError).toBe(false)
  })

  it('reports an error and loads nothing when the response does not match the schema', async () => {
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})
    const { result } = renderEditorHook(twoVersions)

    await respond('v2', { id: 'v2' } as DatastructureVersion)

    await waitFor(() => expect(result.current.hasActiveVersionError).toBe(true))
    expect(result.current.isActiveSessionReady).toBe(false)
    expect(result.current.isActiveVersionLoading).toBe(false)
    expect(consoleError).toHaveBeenCalled()
  })

  it('shows the loading state on a retry after a response that does not match the schema', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    const { result } = renderEditorHook(twoVersions)
    await respond('v2', { id: 'v2' } as DatastructureVersion)
    await waitFor(() => expect(result.current.hasActiveVersionError).toBe(true))

    act(() => {
      void result.current.retryActiveVersion()
    })

    await waitFor(() => expect(result.current.isActiveVersionLoading).toBe(true))
    expect(result.current.hasActiveVersionError).toBe(false)

    await respond('v2')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
  })

  it('loads the active session once it is enabled', async () => {
    const { result, rerender } = renderEditorHook(twoVersions, { isEnabled: false })
    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))

    rerender({ isEnabled: true })
    await respond('v2')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    expect(requestedVersionIds()).toEqual(['v2'])
  })

  it('activates the first session when the active one is removed', async () => {
    const { result } = renderEditorHook(twoVersions, { isEnabled: false })
    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
    act(() => result.current.selectVersion('v1'))

    act(() => result.current.sessionManager.removeSession('v1'))

    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
  })

  describe('description, status and unsaved changes', () => {
    const versionsWithMetadata = datastructureOf([
      { ...summaryOf('v1', '1.0.0'), description: 'First' },
      {
        ...summaryOf('v2', '2.0.0'),
        description: 'Second',
        dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
        inUseByReleased: true,
      },
    ])

    const renderLoaded = async () => {
      const rendered = renderEditorHook(versionsWithMetadata)
      await respond('v2')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      return rendered
    }

    const loadFirstVersion = async (result: { current: ReturnType<typeof useDatastructureEditor> }) => {
      act(() => result.current.selectVersion('v1'))
      await respond('v1')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    }

    const sessionOf = (result: { current: ReturnType<typeof useDatastructureEditor> }, id: string) =>
      result.current.sessionManager.sessions.find(session => session.id === id)

    it('starts with the description and status of each version', async () => {
      const { result } = await renderLoaded()

      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: 'First',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.getVersionMetadata('v2')).toEqual({
        description: 'Second',
        status: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
      })
      expect(result.current.hasUnsavedVersions).toBe(false)
    })

    it('marks a changed description as unsaved and a description changed back as saved', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.setDescription('v2', 'Changed'))

      expect(result.current.getVersionMetadata('v2').description).toBe('Changed')
      expect(sessionOf(result, 'v2')?.dirtyFields).toEqual(new Set(['description']))
      expect(result.current.hasUnsavedVersions).toBe(true)

      act(() => result.current.setDescription('v2', 'Second'))

      expect(sessionOf(result, 'v2')?.isDirty).toBe(false)
      expect(result.current.hasUnsavedVersions).toBe(false)
    })

    it('marks a changed status as unsaved and a status changed back as saved', async () => {
      const { result } = await renderLoaded()
      await loadFirstVersion(result)

      act(() => result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE))

      expect(result.current.getVersionMetadata('v1').status).toBe(DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      expect(sessionOf(result, 'v1')?.dirtyFields).toEqual(new Set(['status']))

      act(() => result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.DRAFT))

      expect(sessionOf(result, 'v1')?.isDirty).toBe(false)
    })

    it('opens the draft-blocked notice instead of setting DRAFT on a version a released entity uses', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.DRAFT))

      expect(result.current.isDraftBlockedNoticeOpen).toBe(true)
      expect(result.current.getVersionMetadata('v2').status).toBe(DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      expect(sessionOf(result, 'v2')?.isDirty).toBe(false)

      act(() => result.current.closeDraftBlockedNotice())

      expect(result.current.isDraftBlockedNoticeOpen).toBe(false)
    })

    it('changes nothing on a session that is not loaded', async () => {
      const { result } = await renderLoaded()

      act(() => {
        result.current.setDescription('v1', 'Changed')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })

      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: 'First',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(sessionOf(result, 'v1')?.isDirty).toBe(false)
    })

    it('keeps the unsaved description and status of a version over a tab switch', async () => {
      const { result } = await renderLoaded()
      await loadFirstVersion(result)
      act(() => {
        result.current.setDescription('v1', 'Changed')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })

      act(() => result.current.selectVersion('v2'))
      act(() => result.current.selectVersion('v1'))

      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: 'Changed',
        status: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
      })
      expect(sessionOf(result, 'v1')?.isDirty).toBe(true)
    })

    it('starts an empty version as an unsaved new draft on the left and activates it', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.startEmptyVersion())

      const [newSession] = result.current.sessionManager.sessions
      expect(result.current.sessionManager.sessions).toHaveLength(3)
      expect(newSession).toMatchObject({ name: 'status.DRAFT', isLoaded: true, isDirty: true })
      expect(result.current.sessionManager.activeSessionId).toBe(newSession.id)
      expect(result.current.isNewVersion(newSession.id)).toBe(true)
      expect(result.current.isNewVersion('v2')).toBe(false)
      expect(result.current.getVersionMetadata(newSession.id)).toEqual({
        description: '',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.hasUnsavedVersions).toBe(true)
    })

    it('builds the form data of a loaded version from its metadata and diagram', async () => {
      const { result } = await renderLoaded()
      act(() => result.current.setDescription('v2', 'Changed'))

      const session = result.current.sessionManager.getLoadedActiveSession()!
      expect(result.current.getVersionFormData('v2')).toEqual({
        id: 'v2',
        version: '2.0.0',
        description: 'Changed',
        dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
        dataStructureVersionSource: DATASTRUCTURE_VERSION_SOURCE.OWN,
        modelName: 'Model v2',
        nodes: session.diagram.nodes,
        edges: session.diagram.edges,
      })
      expect(result.current.getVersionFormData('v1')).toBeNull()
    })

    it('builds the form data of a new version without id and version number', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.startEmptyVersion())

      const newId = result.current.sessionManager.activeSessionId!
      expect(result.current.getVersionFormData(newId)).toMatchObject({ id: '', version: '' })
    })
  })

  describe('read-only flags', () => {
    const draftAndAvailable = datastructureOf([
      summaryOf('draft', null),
      { ...summaryOf('v1', '1.0.0'), dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE },
    ])

    const flagsOf = (result: { current: ReturnType<typeof useDatastructureEditor> }, versionId: string) => ({
      isModelReadOnly: result.current.isModelReadOnly(versionId),
      isStatusReadOnly: result.current.isStatusReadOnly(versionId),
    })

    it('lets a draft be edited in edit mode', () => {
      const { result } = renderEditorHook(draftAndAvailable, { isEnabled: false })

      expect(flagsOf(result, 'draft')).toEqual({ isModelReadOnly: false, isStatusReadOnly: false })
    })

    it('protects model and status outside edit mode', () => {
      const { result } = renderEditorHook(draftAndAvailable, { isEnabled: false, isPageReadOnly: true })

      expect(flagsOf(result, 'draft')).toEqual({ isModelReadOnly: true, isStatusReadOnly: true })
      expect(flagsOf(result, 'v1')).toEqual({ isModelReadOnly: true, isStatusReadOnly: true })
    })

    it('protects the model of a saved available version but lets its status go back to draft', async () => {
      const { result } = renderEditorHook(draftAndAvailable, { isEnabled: false })

      await waitFor(() => expect(flagsOf(result, 'v1')).toEqual({ isModelReadOnly: true, isStatusReadOnly: false }))
    })

    it('protects model and status of a saved available version without the release permission', async () => {
      const { result } = renderEditorHook(draftAndAvailable, { isEnabled: false, canRelease: false })

      await waitFor(() => expect(flagsOf(result, 'v1')).toEqual({ isModelReadOnly: true, isStatusReadOnly: true }))
    })

    it('keeps the model of a saved available version protected while its change to draft is not saved', async () => {
      const { result } = renderEditorHook(draftAndAvailable)
      act(() => result.current.selectVersion('v1'))
      await respond('v1')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))

      act(() => result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.DRAFT))

      expect(result.current.getVersionMetadata('v1').status).toBe(DATASTRUCTURE_STATUS_TYPES.DRAFT)
      expect(flagsOf(result, 'v1')).toEqual({ isModelReadOnly: true, isStatusReadOnly: false })
    })

    it('keeps the flags of the saved status while a changed status is not saved', async () => {
      const { result } = renderEditorHook(draftAndAvailable)
      await respond('draft')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))

      act(() => result.current.setStatus('draft', DATASTRUCTURE_STATUS_TYPES.AVAILABLE))

      expect(result.current.getVersionMetadata('draft').status).toBe(DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      expect(flagsOf(result, 'draft')).toEqual({ isModelReadOnly: false, isStatusReadOnly: false })
    })
  })
})
