import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import { ReactNode } from 'react'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { datastructureVersionQueryKey } from '@/app/services/api/datastructures/versions/clientRequests'
import { apiRequest } from '@/app/services/api/request/apiRequest'
import { exportToJsonSchema } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_TYPES,
  type DatastructureType,
  type DatastructureVersion,
  type DatastructureVersionSummary,
  type VersionIncrement,
} from '@/types/datastructures'

import { useDatastructureEditor } from './useDatastructureEditor'

const translate = (key: string, values?: Record<string, string | number>) =>
  values ? `${key} ${JSON.stringify(values)}` : key

const newVersionLabel = (version: string) => translate('editor.newVersionTab', { version })

vi.mock('next-intl', () => ({
  useTranslations: () => translate,
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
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
  createdAt,
  modifiedAt: createdAt,
  dataStructureId: DATASTRUCTURE_ID,
})

const versionOf = (id: string, modelName: string): DatastructureVersion => ({
  id,
  version: null,
  description: null,
  dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
  modelName,
  model: exportToJsonSchema(diagram(modelName, [cls(`${id}-class`, `Class_${id}`, [])], [])),
  styles: null,
  dataStructure: { id: DATASTRUCTURE_ID, name: 'School', type: DATASTRUCTURE_TYPES.CUSTOM },
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
})

const datastructureOf = (
  versions: DatastructureVersionSummary[],
  type: DatastructureType = DATASTRUCTURE_TYPES.CUSTOM,
): Datastructure => ({
  id: DATASTRUCTURE_ID,
  name: 'School',
  description: null,
  type,
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureVersions: versions,
})

const twoVersions = datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')])

type PendingResponse = { resolve: (version: DatastructureVersion) => void; reject: (error: Error) => void }

const pendingResponses: Record<string, PendingResponse[]> = {}

const requestedVersionIds = () =>
  vi
    .mocked(apiRequest)
    .mock.calls.filter(([{ method }]) => method === 'GET')
    .map(([{ endpoint }]) => endpoint.split('/').at(-1))

type SaveRequest = { method: string; endpoint: string; data?: Partial<DatastructureVersion> }

const SERVER_ID = 'server-1'

const savedVersionOf = ({ endpoint, data }: SaveRequest): DatastructureVersion => {
  const [versionId, action] = endpoint.endsWith('/versions') ? [SERVER_ID] : endpoint.split('/versions/')[1].split('/')
  const status = { release: 'AVAILABLE', unrelease: 'DRAFT' }[action] ?? 'DRAFT'
  return {
    ...versionOf(versionId, data?.modelName ?? `Model ${versionId}`),
    ...data,
    id: versionId,
    version: '9.0.0',
    dataStructureVersionStatus: status as DatastructureVersion['dataStructureVersionStatus'],
  }
}

const saveRequest = vi.fn((request: SaveRequest) => Promise.resolve({ data: savedVersionOf(request) }))

const saveRequests = () => saveRequest.mock.calls.map(([{ method, endpoint }]) => `${method} ${endpoint}`)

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

interface HookProps {
  isEnabled: boolean
  datastructure: Datastructure
  isSaveLocked?: boolean
}

const renderEditorHook = (datastructure: Datastructure, options: RenderOptions = {}) => {
  const { isEnabled = true, isPageReadOnly = false, canRelease = true } = options
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  )
  const initialProps: HookProps = { isEnabled, datastructure }
  const rendered = renderHook(
    ({ isSaveLocked = false, ...props }: HookProps) =>
      useDatastructureEditor({ ...props, isSaveLocked, isPageReadOnly, canRelease }),
    { wrapper, initialProps },
  )
  return { ...rendered, queryClient }
}

describe('useDatastructureEditor', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  beforeEach(() => {
    vi.clearAllMocks()
    for (const versionId of Object.keys(pendingResponses)) delete pendingResponses[versionId]
    saveRequest.mockImplementation(request => Promise.resolve({ data: savedVersionOf(request) }))
    vi.mocked(apiRequest).mockImplementation(request => {
      if (request.method !== 'GET') return saveRequest(request as SaveRequest) as ReturnType<typeof apiRequest>
      const { endpoint } = request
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

  describe('version in the URL', () => {
    const versionInUrl = () => new URLSearchParams(window.location.search).get('version')

    it('opens the version from the URL', async () => {
      window.history.replaceState(null, '', '/datastructures/ds-1?tab=structureDefinition&version=v1')

      const { result } = renderEditorHook(twoVersions)

      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v1'))
      await respond('v1')
      expect(requestedVersionIds()).toEqual(['v1'])
    })

    it('opens the first tab for an unknown version', async () => {
      window.history.replaceState(null, '', '/datastructures/ds-1?version=gone')

      const { result } = renderEditorHook(twoVersions)

      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
    })

    it('writes the active version into the URL and keeps the other parameters', async () => {
      window.history.replaceState(null, '', '/datastructures/ds-1?mode=edit&tab=structureDefinition')
      const { result } = renderEditorHook(twoVersions)
      await waitFor(() => expect(versionInUrl()).toBe('v2'))

      act(() => result.current.selectVersion('v1'))

      await waitFor(() => expect(versionInUrl()).toBe('v1'))
      expect(window.location.pathname).toBe('/datastructures/ds-1')
      expect(new URLSearchParams(window.location.search).get('mode')).toBe('edit')
      expect(new URLSearchParams(window.location.search).get('tab')).toBe('structureDefinition')
    })

    it('writes no version while the versions tab is not shown', async () => {
      const { result } = renderEditorHook(twoVersions, { isEnabled: false })

      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
      expect(versionInUrl()).toBeNull()
    })

    it('writes no version while a save is in progress and writes it afterwards', async () => {
      const { result, rerender } = renderEditorHook(twoVersions)
      await waitFor(() => expect(versionInUrl()).toBe('v2'))

      rerender({ isEnabled: true, datastructure: twoVersions, isSaveLocked: true })
      act(() => result.current.selectVersion('v1'))
      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v1'))
      expect(versionInUrl()).toBe('v2')

      rerender({ isEnabled: true, datastructure: twoVersions, isSaveLocked: false })
      await waitFor(() => expect(versionInUrl()).toBe('v1'))
    })

    it('writes no id of a new tab into the URL', async () => {
      const { result } = renderEditorHook(twoVersions)
      await waitFor(() => expect(versionInUrl()).toBe('v2'))

      act(() => result.current.startEmptyVersion('MINOR'))

      await waitFor(() =>
        expect(result.current.isNewVersion(result.current.sessionManager.activeSessionId!)).toBe(true),
      )
      expect(versionInUrl()).toBe('v2')
    })
  })

  it('loads the active session once it is enabled', async () => {
    const { result, rerender } = renderEditorHook(twoVersions, { isEnabled: false })
    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))

    rerender({ isEnabled: true, datastructure: twoVersions })
    await respond('v2')

    await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
    expect(requestedVersionIds()).toEqual(['v2'])
  })

  it('activates the previous session when the active last one is closed', async () => {
    const { result } = renderEditorHook(twoVersions, { isEnabled: false })
    await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
    act(() => result.current.selectVersion('v1'))

    act(() => result.current.sessionManager.closeSession('v1'))

    expect(result.current.sessionManager.activeSessionId).toBe('v2')
  })

  it('activates the session at the same position when the active one in the middle is closed', async () => {
    const { result } = renderEditorHook(
      datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf('v3', '3.0.0')]),
      { isEnabled: false },
    )
    await waitFor(() => expect(result.current.sessionManager.sessions).toHaveLength(3))
    act(() => result.current.selectVersion('v2'))

    act(() => result.current.sessionManager.closeSession('v2'))

    expect(result.current.sessionManager.sessions.map(({ id }) => id)).toEqual(['v3', 'v1'])
    expect(result.current.sessionManager.activeSessionId).toBe('v1')
  })

  describe('after a page refresh', () => {
    type Rendered = ReturnType<typeof renderEditorHook>

    const refresh = (rerender: Rendered['rerender'], versions: DatastructureVersionSummary[]) =>
      act(() => rerender({ isEnabled: true, datastructure: datastructureOf(versions) }))

    const renderActiveLoaded = async () => {
      const rendered = renderEditorHook(twoVersions)
      await respond('v2')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      return rendered
    }

    const sessionIds = (result: Rendered['result']) => result.current.sessionManager.sessions.map(({ id }) => id)

    it('adds new versions as unloaded sessions by version number behind the new tabs', async () => {
      const { result, rerender } = await renderActiveLoaded()
      act(() => result.current.startEmptyVersion('MINOR'))
      const newId = result.current.sessionManager.activeSessionId

      refresh(rerender, [
        summaryOf('v1', '1.0.0'),
        summaryOf('v2', '2.0.0'),
        summaryOf('v3', '3.0.0'),
        summaryOf('v15', '1.5.0'),
      ])

      await waitFor(() => expect(sessionIds(result)).toEqual([newId, 'v3', 'v2', 'v15', 'v1']))
      expect(result.current.sessionManager.sessions[1]).toMatchObject({ name: 'Version 3.0.0', isLoaded: false })
      expect(result.current.sessionManager.activeSessionId).toBe(newId)
    })

    it('activates the tab at the same position when the active version in the middle is deleted', async () => {
      const { result, rerender } = renderEditorHook(
        datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf('v3', '3.0.0')]),
        { isEnabled: false },
      )
      await waitFor(() => expect(sessionIds(result)).toEqual(['v3', 'v2', 'v1']))
      act(() => result.current.selectVersion('v2'))

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v3', '3.0.0')])

      await waitFor(() => expect(sessionIds(result)).toEqual(['v3', 'v1']))
      expect(result.current.sessionManager.activeSessionId).toBe('v1')
    })

    it('removes a deleted version with its cached response and activates its neighbour', async () => {
      const { result, rerender, queryClient } = await renderActiveLoaded()
      act(() => result.current.selectVersion('v1'))
      await respond('v1')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
      expect(queryClient.getQueryData(datastructureVersionQueryKey(DATASTRUCTURE_ID, 'v1'))).toBeDefined()

      refresh(rerender, [summaryOf('v2', '2.0.0')])

      await waitFor(() => expect(sessionIds(result)).toEqual(['v2']))
      expect(result.current.sessionManager.activeSessionId).toBe('v2')
      expect(queryClient.getQueryData(datastructureVersionQueryKey(DATASTRUCTURE_ID, 'v1'))).toBeUndefined()
    })

    it('keeps the unsaved changes and the active session when another version is deleted', async () => {
      const { result, rerender } = await renderActiveLoaded()
      act(() => result.current.setDescription('v2', 'Changed'))

      refresh(rerender, [summaryOf('v2', '2.0.0')])

      await waitFor(() => expect(sessionIds(result)).toEqual(['v2']))
      expect(result.current.sessionManager.sessions[0]).toMatchObject({ isLoaded: true, isDirty: true })
      expect(result.current.getVersionMetadata('v2').description).toBe('Changed')
      expect(result.current.sessionManager.activeSessionId).toBe('v2')
    })

    it('gives the server id of a saved new tab and the id itself for any other version', async () => {
      const { result } = await renderActiveLoaded()
      act(() => result.current.startEmptyVersion('MINOR'))
      const newId = result.current.sessionManager.activeSessionId!
      expect(result.current.savedIdOf(newId)).toBe(newId)

      await act(async () => {
        await result.current.saveAllVersions()
      })

      expect(result.current.savedIdOf(newId)).toBe(SERVER_ID)
      expect(result.current.savedIdOf('v1')).toBe('v1')
    })

    it('keeps a just created version until the version list contains it and removes it once it is deleted', async () => {
      const { result, rerender } = await renderActiveLoaded()
      act(() => result.current.startEmptyVersion('MINOR'))
      await act(async () => {
        await result.current.saveAllVersions()
      })

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')])
      expect(sessionIds(result)).toEqual([SERVER_ID, 'v2', 'v1'])
      expect(result.current.isNewVersion(SERVER_ID)).toBe(false)

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf(SERVER_ID, '9.0.0')])
      expect(sessionIds(result)).toEqual([SERVER_ID, 'v2', 'v1'])
      expect(result.current.isNewVersion(SERVER_ID)).toBe(false)

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')])
      await waitFor(() => expect(sessionIds(result)).toEqual(['v2', 'v1']))
    })

    it('activates a version created on the server once the refreshed list contains it', async () => {
      const { result, rerender } = await renderActiveLoaded()

      act(() => result.current.activateVersionWhenListed('v3'))
      expect(result.current.sessionManager.activeSessionId).toBe('v2')

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf('v3', '2.1.0')])

      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v3'))
      act(() => result.current.selectVersion('v1'))
      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf('v3', '2.1.0')])
      expect(result.current.sessionManager.activeSessionId).toBe('v1')
    })

    it('updates the tab label and keeps the model name', async () => {
      const { result, rerender } = await renderActiveLoaded()

      refresh(rerender, [summaryOf('v1', '1.0.0'), summaryOf('v2', '2.1.0')])

      await waitFor(() => expect(result.current.sessionManager.sessions[0].name).toBe('Version 2.1.0'))
      const [session] = result.current.sessionManager.sessions
      expect(session.isLoaded && session.diagram.name).toBe('Model v2')
    })

    it('takes the saved description and status of the refreshed list and keeps the changed ones', async () => {
      const { result, rerender } = await renderActiveLoaded()
      act(() => result.current.setDescription('v2', 'Changed'))

      refresh(rerender, [
        { ...summaryOf('v1', '1.0.0'), description: 'From server' },
        {
          ...summaryOf('v2', '2.0.0'),
          description: 'From server',
          dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
        },
      ])

      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: 'From server',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.getVersionMetadata('v2')).toEqual({
        description: 'Changed',
        status: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
      })
      expect(result.current.isModelReadOnly('v2')).toBe(true)
      act(() => result.current.setDescription('v2', 'From server'))
      expect(result.current.sessionManager.sessions.find(session => session.id === 'v2')?.isDirty).toBe(false)
    })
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

      act(() => result.current.startEmptyVersion('MINOR'))

      const [newSession] = result.current.sessionManager.sessions
      expect(result.current.sessionManager.sessions).toHaveLength(3)
      expect(newSession).toMatchObject({ name: newVersionLabel('2.1.0'), isLoaded: true, isDirty: true })
      expect(result.current.sessionManager.activeSessionId).toBe(newSession.id)
      expect(result.current.isNewVersion(newSession.id)).toBe(true)
      expect(result.current.isNewVersion('v2')).toBe(false)
      expect(result.current.getVersionMetadata(newSession.id)).toEqual({
        description: '',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.hasUnsavedVersions).toBe(true)
    })

    it('removes only unsaved new tabs with their metadata and activates the neighbour', async () => {
      const { result } = await renderLoaded()
      act(() => result.current.startEmptyVersion('MINOR'))
      const newId = result.current.sessionManager.activeSessionId!
      act(() => result.current.setDescription(newId, 'New'))

      act(() => result.current.removeNewVersion('v2'))
      act(() => result.current.removeNewVersion(newId))

      expect(result.current.sessionManager.sessions.map(({ id }) => id)).toEqual(['v2', 'v1'])
      expect(result.current.sessionManager.activeSessionId).toBe('v2')
      expect(result.current.getVersionMetadata(newId)).toEqual({
        description: '',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.hasUnsavedVersions).toBe(false)
    })

    describe('expected version numbers', () => {
      const labels = (result: { current: ReturnType<typeof useDatastructureEditor> }) =>
        result.current.sessionManager.sessions.map(({ name }) => name)

      it('labels new tabs with their expected numbers in the order they were started', async () => {
        const { result } = await renderLoaded()

        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MAJOR'))

        expect(labels(result).slice(0, 3)).toEqual([
          newVersionLabel('3.0.0'),
          newVersionLabel('2.2.0'),
          newVersionLabel('2.1.0'),
        ])
      })

      it('labels the other new tabs again when a new tab is removed', async () => {
        const { result } = await renderLoaded()
        act(() => result.current.startEmptyVersion('MINOR'))
        const firstNewId = result.current.sessionManager.activeSessionId!
        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MAJOR'))

        act(() => result.current.removeNewVersion(firstNewId))

        expect(labels(result).slice(0, 2)).toEqual([newVersionLabel('3.0.0'), newVersionLabel('2.1.0')])
      })

      it('labels a new tab after a reset as if the discarded tabs never existed', async () => {
        const { result } = await renderLoaded()
        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MINOR'))

        act(() => result.current.resetAllVersions())
        act(() => result.current.startEmptyVersion('MINOR'))

        expect(labels(result)).toEqual([newVersionLabel('2.1.0'), 'Version 2.0.0', 'Version 1.0.0'])
      })

      it('counts the open new tabs for the next numbers', async () => {
        const { result } = await renderLoaded()
        expect(result.current.nextVersionNumbers).toEqual({ major: '3.0.0', minor: '2.1.0' })

        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MAJOR'))

        expect(result.current.nextVersionNumbers).toEqual({ major: '4.0.0', minor: '3.1.0' })
      })

      it('labels the new tabs again when the version list changes after a refresh', async () => {
        const { result, rerender } = await renderLoaded()
        act(() => result.current.startEmptyVersion('MINOR'))
        act(() => result.current.startEmptyVersion('MAJOR'))

        act(() =>
          rerender({
            isEnabled: true,
            datastructure: datastructureOf([...versionsWithMetadata.dataStructureVersions, summaryOf('v3', '3.0.0')]),
          }),
        )

        await waitFor(() =>
          expect(labels(result).slice(0, 2)).toEqual([newVersionLabel('4.0.0'), newVersionLabel('3.1.0')]),
        )
      })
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
        modelName: 'Model v2',
        nodes: session.diagram.nodes,
        edges: session.diagram.edges,
      })
      expect(result.current.getVersionFormData('v1')).toBeNull()
    })

    it('builds the form data of a new version without id and version number', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.startEmptyVersion('MINOR'))

      const newId = result.current.sessionManager.activeSessionId!
      expect(result.current.getVersionFormData(newId)).toMatchObject({ id: '', version: '' })
    })

    it('names the model of a new version after the data structure', async () => {
      const { result } = await renderLoaded()

      act(() => result.current.startEmptyVersion('MINOR'))

      const newId = result.current.sessionManager.activeSessionId!
      expect(result.current.getVersionFormData(newId)?.modelName).toBe('School')
    })
  })

  describe('read-only flags', () => {
    const draftAndAvailableVersions = [
      summaryOf('draft', null),
      { ...summaryOf('v1', '1.0.0'), dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE },
    ]
    const draftAndAvailable = datastructureOf(draftAndAvailableVersions)

    const flagsOf = (result: { current: ReturnType<typeof useDatastructureEditor> }, versionId: string) => ({
      isModelReadOnly: result.current.isModelReadOnly(versionId),
      isStatusReadOnly: result.current.isStatusReadOnly(versionId),
    })

    it('protects model and status of a standard version and offers no empty start', () => {
      const { result } = renderEditorHook(datastructureOf(draftAndAvailableVersions, DATASTRUCTURE_TYPES.STANDARD), {
        isEnabled: false,
      })

      expect(flagsOf(result, 'draft')).toEqual({ isModelReadOnly: true, isStatusReadOnly: true })
      expect(result.current.isStandardVersion('draft')).toBe(true)
      expect(result.current.canStartEmpty).toBe(false)
      act(() => result.current.startEmptyVersion('MINOR'))
      expect(result.current.sessionManager.sessions).toHaveLength(2)
    })

    it('offers an empty start for a custom data structure', () => {
      const { result } = renderEditorHook(draftAndAvailable, { isEnabled: false })

      expect(result.current.canStartEmpty).toBe(true)
      expect(result.current.isStandardVersion('draft')).toBe(false)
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

  describe('saveAllVersions', () => {
    const savableVersions = datastructureOf([
      { ...summaryOf('v1', '1.0.0'), description: 'First' },
      {
        ...summaryOf('v2', '2.0.0'),
        description: 'Second',
        dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
      },
    ])
    const v1Endpoint = `/datastructures/${DATASTRUCTURE_ID}/versions/v1`
    const v2Endpoint = `/datastructures/${DATASTRUCTURE_ID}/versions/v2`

    type HookResult = { current: ReturnType<typeof useDatastructureEditor> }

    const renderBothLoaded = async () => {
      const rendered = renderEditorHook(savableVersions)
      await respond('v2')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      act(() => rendered.result.current.selectVersion('v1'))
      await respond('v1')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      return rendered
    }

    const save = async (result: HookResult) => {
      let isSaved = false
      await act(async () => {
        isSaved = (await result.current.saveAllVersions()).isSaved
      })
      return isSaved
    }

    const sessionOf = (result: HookResult, id: string) =>
      result.current.sessionManager.sessions.find(session => session.id === id)

    const replaceDiagram = (result: HookResult, versionId: string, classNames: string[]) =>
      act(() =>
        result.current.sessionManager.updateSessionDiagram(
          versionId,
          diagram(
            'Model',
            classNames.map(name => cls(name, name, [])),
            [],
          ),
        ),
      )

    const notSavedMessage = (version: string, reason: string) =>
      `errors.versionNotSaved ${JSON.stringify({ version, reason })}`

    it('saves nothing and succeeds when no version has unsaved changes', async () => {
      const { result } = await renderBothLoaded()

      expect(await save(result)).toBe(true)
      expect(saveRequests()).toEqual([])
      expect(toast.success).not.toHaveBeenCalled()
    })

    it('patches only the changed version and leaves it saved, labelled and cached', async () => {
      const { result, queryClient } = await renderBothLoaded()
      act(() => result.current.setDescription('v1', 'Changed'))

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`PATCH ${v1Endpoint}`])
      expect(saveRequest.mock.calls[0][0].data).toMatchObject({
        description: 'Changed',
        modelName: 'Model v1',
      })
      expect(saveRequest.mock.calls[0][0].data).not.toHaveProperty('id')
      expect(sessionOf(result, 'v1')).toMatchObject({ isDirty: false, name: 'Version 9.0.0' })
      expect(result.current.getVersionMetadata('v1').description).toBe('Changed')
      expect(result.current.hasUnsavedVersions).toBe(false)
      expect(queryClient.getQueryData(datastructureVersionQueryKey(DATASTRUCTURE_ID, 'v1'))).toMatchObject({
        data: { id: 'v1', version: '9.0.0', description: 'Changed' },
      })
      expect(result.current.loadedVersions.v1.version).toBe('9.0.0')
      expect(toast.success).toHaveBeenCalledWith('messages.versionsSaved')
    })

    it('saves the positions by member key, no diagram in the styles, and keeps them after the save', async () => {
      const { result } = await renderBothLoaded()
      const positioned = diagram('Model', [cls('Alpha', 'Alpha', [])], [])
      positioned.nodes[0].position = { x: 11, y: 12 }
      act(() => {
        result.current.sessionManager.updateSessionDiagram('v1', positioned)
        result.current.sessionManager.markSessionDirty('v1', 'model')
      })

      expect(await save(result)).toBe(true)

      expect(saveRequest.mock.calls[0][0].data).toHaveProperty('styles', { nodePositions: { Alpha: { x: 11, y: 12 } } })

      const savedSession = sessionOf(result, 'v1')
      expect(savedSession?.isLoaded && savedSession.diagram.nodes.map(node => node.position)).toEqual([
        { x: 11, y: 12 },
      ])
    })

    it('releases a version whose status changed to available without patching it', async () => {
      const { result } = await renderBothLoaded()
      act(() => result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE))

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`POST ${v1Endpoint}/release`])
      expect(sessionOf(result, 'v1')?.isDirty).toBe(false)
      expect(result.current.isModelReadOnly('v1')).toBe(true)
    })

    it('unreleases a saved available version without checking its names', async () => {
      const { result } = await renderBothLoaded()
      replaceDiagram(result, 'v2', ['Invalid name'])
      act(() => result.current.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.DRAFT))

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`POST ${v2Endpoint}/unrelease`])
      expect(result.current.isModelReadOnly('v2')).toBe(false)
    })

    it('patches a changed version before it releases it', async () => {
      const { result } = await renderBothLoaded()
      act(() => {
        result.current.setDescription('v1', 'Changed')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`PATCH ${v1Endpoint}`, `POST ${v1Endpoint}/release`])
    })

    it('marks a version without content or status change as saved without a request', async () => {
      const { result } = await renderBothLoaded()
      replaceDiagram(result, 'v1', ['First'])

      expect(sessionOf(result, 'v1')?.isDirty).toBe(true)
      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([])
      expect(sessionOf(result, 'v1')?.isDirty).toBe(false)
    })

    const startNewVersion = (
      result: HookResult,
      status: DatastructureVersion['dataStructureVersionStatus'] = DATASTRUCTURE_STATUS_TYPES.DRAFT,
      versionIncrement: VersionIncrement = 'MINOR',
    ) => {
      act(() => result.current.startEmptyVersion(versionIncrement))
      const newId = result.current.sessionManager.activeSessionId!
      replaceDiagram(result, newId, ['First'])
      act(() => {
        result.current.setDescription(newId, 'New')
        result.current.setStatus(newId, status)
      })
      return newId
    }

    it('creates a new tab and replaces its temporary id by the server id at the same position', async () => {
      const { result, queryClient } = await renderBothLoaded()
      const newId = startNewVersion(result)

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`POST /datastructures/${DATASTRUCTURE_ID}/versions`])
      expect(saveRequest.mock.calls[0][0].data).toMatchObject({
        description: 'New',
        versionIncrement: 'MINOR',
        model: expect.objectContaining({ $ref: '#/$defs/First' }),
      })
      expect(saveRequest.mock.calls[0][0].data).not.toHaveProperty('id')
      const [savedSession] = result.current.sessionManager.sessions
      expect(savedSession).toMatchObject({ id: SERVER_ID, name: 'Version 9.0.0', isLoaded: true, isDirty: false })
      expect(result.current.sessionManager.sessions.some(session => session.id === newId)).toBe(false)
      expect(result.current.sessionManager.activeSessionId).toBe(SERVER_ID)
      expect(queryClient.getQueryData(datastructureVersionQueryKey(DATASTRUCTURE_ID, SERVER_ID))).toMatchObject({
        data: { id: SERVER_ID },
      })
      expect(toast.success).toHaveBeenCalledWith('messages.versionsSaved')
    })

    it('releases a new available version under its server id', async () => {
      const { result } = await renderBothLoaded()
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.AVAILABLE)

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([
        `POST /datastructures/${DATASTRUCTURE_ID}/versions`,
        `POST /datastructures/${DATASTRUCTURE_ID}/versions/${SERVER_ID}/release`,
      ])
      expect(result.current.isModelReadOnly(SERVER_ID)).toBe(true)
    })

    it('keeps the status unsaved under the server id when the release of a new version fails', async () => {
      const { result } = await renderBothLoaded()
      saveRequest.mockImplementation(request =>
        request.endpoint.endsWith('/release')
          ? Promise.reject(new Error('request failed'))
          : Promise.resolve({ data: savedVersionOf(request) }),
      )
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.AVAILABLE)

      expect(await save(result)).toBe(false)

      expect(result.current.getVersionMetadata(SERVER_ID).status).toBe(DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      expect(sessionOf(result, SERVER_ID)?.dirtyFields).toEqual(new Set(['status']))
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 9.0.0', 'errors.statusChangeError'))
    })

    it('knows a created version as pending until the version list contains it', async () => {
      const { result } = await renderBothLoaded()
      startNewVersion(result)
      expect(result.current.isPendingVersion(SERVER_ID)).toBe(false)

      await save(result)

      expect(result.current.isPendingVersion(SERVER_ID)).toBe(true)
      expect(result.current.isPendingVersion('v1')).toBe(false)
    })

    it('patches a created version on the next save before the page is refreshed', async () => {
      const { result } = await renderBothLoaded()
      startNewVersion(result)
      await save(result)

      expect(result.current.isNewVersion(SERVER_ID)).toBe(false)
      expect(result.current.getVersionFormData(SERVER_ID)).toMatchObject({ id: SERVER_ID, version: '9.0.0' })
      act(() => result.current.setDescription(SERVER_ID, 'Changed'))
      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([
        `POST /datastructures/${DATASTRUCTURE_ID}/versions`,
        `PATCH /datastructures/${DATASTRUCTURE_ID}/versions/${SERVER_ID}`,
      ])
    })

    it('sends no status when it creates or patches a version', async () => {
      const { result } = await renderBothLoaded()
      act(() => result.current.setDescription('v1', 'Changed'))
      startNewVersion(result)

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`PATCH ${v1Endpoint}`, `POST /datastructures/${DATASTRUCTURE_ID}/versions`])
      saveRequest.mock.calls.forEach(([request]) =>
        expect(request.data).not.toHaveProperty('dataStructureVersionStatus'),
      )
    })

    it('sends the increment a new tab was started with', async () => {
      const { result } = await renderBothLoaded()
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.DRAFT, 'MAJOR')

      expect(await save(result)).toBe(true)

      expect(saveRequest.mock.calls[0][0].data).toMatchObject({ versionIncrement: 'MAJOR' })
    })

    it.each([
      [
        'its number was just taken',
        mockApiError(409, 'Version 2.1.0 already exists', 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'),
        'errors.versionNumberTaken',
      ],
      [
        'the model registry cannot be reached',
        mockApiError(503, 'The model registry is currently unavailable', 'urn:civitas:error:REGISTRY_UNAVAILABLE'),
        'errors.registryUnavailable',
      ],
    ])('names the reason when a new version cannot be created because %s', async (_case, error, reason) => {
      const { result } = await renderBothLoaded()
      saveRequest.mockRejectedValueOnce(error)
      const newId = startNewVersion(result)

      expect(await save(result)).toBe(false)

      expect(toast.error).toHaveBeenCalledWith(notSavedMessage(newVersionLabel('2.1.0'), reason))
      expect(result.current.isNewVersion(newId)).toBe(true)
      expect(sessionOf(result, newId)?.isDirty).toBe(true)
    })

    it.each([
      ['removed', (result: HookResult, versionId: string) => result.current.removeNewVersion(versionId)],
      ['discarded', (result: HookResult) => result.current.resetAllVersions()],
    ])('sends the increment of the next new tab after a new tab was %s', async (_case, discard) => {
      const { result } = await renderBothLoaded()
      const discardedId = startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.DRAFT, 'MAJOR')
      act(() => discard(result, discardedId))
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.DRAFT, 'MINOR')

      expect(await save(result)).toBe(true)

      expect(saveRequests()).toEqual([`POST /datastructures/${DATASTRUCTURE_ID}/versions`])
      expect(saveRequest.mock.calls[0][0].data).toMatchObject({ versionIncrement: 'MINOR' })
    })

    it('names a new version that cannot be created and keeps it unsaved', async () => {
      const { result } = await renderBothLoaded()
      saveRequest.mockRejectedValueOnce(new Error('request failed'))
      const newId = startNewVersion(result)

      expect(await save(result)).toBe(false)

      expect(toast.error).toHaveBeenCalledWith(notSavedMessage(newVersionLabel('2.1.0'), 'errors.creationError'))
      expect(sessionOf(result, newId)?.isDirty).toBe(true)
    })

    it('saves nothing, names the version with the reason and activates it when its form data is invalid', async () => {
      const { result } = await renderBothLoaded()
      act(() => {
        result.current.setDescription('v1', '')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
        result.current.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.DRAFT)
        result.current.selectVersion('v2')
      })

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 1.0.0', 'errors.formInvalid'))
      expect(result.current.sessionManager.activeSessionId).toBe('v1')
    })

    it('saves the new tabs oldest first', async () => {
      const { result } = await renderBothLoaded()
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.DRAFT, 'MAJOR')
      startNewVersion(result, DATASTRUCTURE_STATUS_TYPES.DRAFT, 'MINOR')

      expect(await save(result)).toBe(true)

      expect(saveRequest.mock.calls.map(([request]) => request.data)).toEqual([
        expect.objectContaining({ versionIncrement: 'MAJOR' }),
        expect.objectContaining({ versionIncrement: 'MINOR' }),
      ])
    })

    it('names an invalid saved version before an invalid new tab', async () => {
      const { result } = await renderBothLoaded()
      const newId = startNewVersion(result)
      act(() => {
        result.current.setDescription(newId, '')
        result.current.setStatus(newId, DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
        result.current.setDescription('v1', '')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 1.0.0', 'errors.formInvalid'))
    })

    it('counts the number of a just created version for the labels of the other new tabs', async () => {
      const { result } = await renderBothLoaded()
      saveRequest
        .mockImplementationOnce(request => Promise.resolve({ data: { ...savedVersionOf(request), version: '2.1.0' } }))
        .mockRejectedValueOnce(new Error('request failed'))
      startNewVersion(result)
      const failingId = startNewVersion(result)

      expect(await save(result)).toBe(false)

      expect(sessionOf(result, failingId)?.name).toBe(newVersionLabel('2.2.0'))
      expect(result.current.nextVersionNumbers.minor).toBe('2.3.0')
    })

    it('marks the missing description of a version that cannot be saved until it is changed', async () => {
      const { result } = await renderBothLoaded()
      act(() => {
        result.current.setDescription('v1', '')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })
      expect(result.current.getDescriptionError('v1')).toBeUndefined()

      expect(await save(result)).toBe(false)
      expect(result.current.getDescriptionError('v1')).toBe('errors.descriptionRequired')
      expect(result.current.getDescriptionError('v2')).toBeUndefined()

      act(() => result.current.setDescription('v1', 'First'))
      expect(result.current.getDescriptionError('v1')).toBeUndefined()
    })

    it('removes the mark of the missing description on a status change', async () => {
      const { result } = await renderBothLoaded()
      act(() => {
        result.current.setDescription('v1', '')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })
      await save(result)
      expect(result.current.getDescriptionError('v1')).toBe('errors.descriptionRequired')

      act(() => result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.DRAFT))
      expect(result.current.getDescriptionError('v1')).toBeUndefined()
    })

    it('checks the versions without a request', async () => {
      const { result } = await renderBothLoaded()
      act(() => {
        result.current.setDescription('v1', '')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
        result.current.selectVersion('v2')
      })

      let isValid = true
      act(() => {
        isValid = result.current.validateVersions()
      })

      expect(isValid).toBe(false)
      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 1.0.0', 'errors.formInvalid'))
      expect(result.current.sessionManager.activeSessionId).toBe('v1')
      expect(result.current.getDescriptionError('v1')).toBe('errors.descriptionRequired')
    })

    it('accepts versions that can be saved', async () => {
      const { result } = await renderBothLoaded()
      act(() => result.current.setDescription('v1', 'Changed'))

      expect(result.current.validateVersions()).toBe(true)
      expect(toast.error).not.toHaveBeenCalled()
    })

    it('never patches a saved available version', async () => {
      const { result } = await renderBothLoaded()
      act(() => result.current.setDescription('v2', 'Changed'))

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 2.0.0', 'messages.isAvailableModelHint'))
    })

    it('refuses a diagram with invalid names', async () => {
      const { result } = await renderBothLoaded()
      replaceDiagram(result, 'v1', ['Invalid name'])
      act(() => result.current.sessionManager.markSessionDirty('v1', 'model'))

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 1.0.0', 'nameValidation.invalidNames'))
    })

    it('refuses a diagram without a single root', async () => {
      const { result } = await renderBothLoaded()
      replaceDiagram(result, 'v1', ['First', 'Second'])
      act(() => result.current.sessionManager.markSessionDirty('v1', 'model'))

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([])
      expect(toast.error).toHaveBeenCalledWith(
        notSavedMessage('Version 1.0.0', `rootValidation.ambiguousRoot ${JSON.stringify({ names: 'First, Second' })}`),
      )
    })

    it('names a failed version, keeps it unsaved and saves the others', async () => {
      const { result } = await renderBothLoaded()
      saveRequest.mockImplementation(request =>
        request.endpoint === v1Endpoint
          ? Promise.reject(new Error('request failed'))
          : Promise.resolve({ data: savedVersionOf(request) }),
      )
      act(() => {
        result.current.setDescription('v1', 'Changed')
        result.current.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.DRAFT)
      })

      expect(await save(result)).toBe(false)

      expect(saveRequests()).toEqual([`POST ${v2Endpoint}/unrelease`, `PATCH ${v1Endpoint}`])
      expect(toast.error).toHaveBeenCalledWith(
        notSavedMessage(
          'Version 1.0.0',
          `errors.updateError ${JSON.stringify({ item: 'items.datastructureVersion' })}`,
        ),
      )
      expect(toast.success).not.toHaveBeenCalled()
      expect(sessionOf(result, 'v1')?.isDirty).toBe(true)
      expect(sessionOf(result, 'v2')?.isDirty).toBe(false)
    })

    it('names a version whose patch fails because it is in use', async () => {
      const { result } = await renderBothLoaded()
      saveRequest.mockRejectedValueOnce(mockApiError(409, 'still referenced', 'urn:civitas:error:RESOURCE_IN_USE'))
      act(() => result.current.setDescription('v1', 'Changed'))

      expect(await save(result)).toBe(false)

      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 1.0.0', 'errors.inUseError'))
      expect(sessionOf(result, 'v1')?.isDirty).toBe(true)
    })

    it('keeps the status unsaved when the release fails after the patch', async () => {
      const { result } = await renderBothLoaded()
      saveRequest.mockImplementation(request =>
        request.endpoint.endsWith('/release')
          ? Promise.reject(new Error('request failed'))
          : Promise.resolve({ data: savedVersionOf(request) }),
      )
      act(() => {
        result.current.setDescription('v1', 'Changed')
        result.current.setStatus('v1', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
      })

      expect(await save(result)).toBe(false)

      expect(toast.error).toHaveBeenCalledWith(notSavedMessage('Version 9.0.0', 'errors.statusChangeError'))
      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: 'Changed',
        status: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
      })
      expect(sessionOf(result, 'v1')?.dirtyFields).toEqual(new Set(['status']))
    })

    it('locks model and status while the save runs and sends nothing for a second call', async () => {
      const { result } = await renderBothLoaded()
      let finishSave = () => {}
      saveRequest.mockImplementation(
        request =>
          new Promise(resolve => {
            finishSave = () => resolve({ data: savedVersionOf(request) })
          }),
      )
      act(() => result.current.setDescription('v1', 'Changed'))

      let firstSave: Promise<unknown> = Promise.resolve()
      let isSecondSaved = true
      await act(async () => {
        firstSave = result.current.saveAllVersions()
        isSecondSaved = (await result.current.saveAllVersions()).isSaved
      })

      expect(isSecondSaved).toBe(false)
      expect(result.current.isSavingVersions).toBe(true)
      expect(result.current.isSaveInProgress).toBe(true)
      expect(result.current.isModelReadOnly('v1')).toBe(true)
      expect(result.current.isStatusReadOnly('v1')).toBe(true)

      await act(async () => {
        finishSave()
        await firstSave
      })

      expect(saveRequests()).toEqual([`PATCH ${v1Endpoint}`])
      expect(result.current.isSavingVersions).toBe(false)
      expect(result.current.isModelReadOnly('v1')).toBe(false)
      expect(result.current.isStatusReadOnly('v1')).toBe(false)
    })
  })

  describe('resetAllVersions', () => {
    type HookResult = ReturnType<typeof renderEditorHook>['result']

    const renderBothLoaded = async () => {
      const rendered = renderEditorHook(twoVersions)
      await respond('v2')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      act(() => rendered.result.current.selectVersion('v1'))
      await respond('v1')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      return rendered
    }

    const changeVersion = (result: HookResult, versionId: string) =>
      act(() => {
        result.current.setDescription(versionId, 'Changed')
        result.current.setStatus(versionId, DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
        result.current.sessionManager.updateSessionDiagram(versionId, diagram('Changed model', [], []))
      })

    const sessionOf = (result: HookResult, id: string) =>
      result.current.sessionManager.sessions.find(session => session.id === id)

    it('discards changes and new tabs and puts back the loaded versions without the cache or a new request', async () => {
      const { result, queryClient, rerender } = await renderBothLoaded()
      changeVersion(result, 'v1')
      act(() =>
        rerender({
          isEnabled: true,
          datastructure: datastructureOf([summaryOf('v1', '1.1.0'), summaryOf('v2', '2.0.0')]),
        }),
      )
      act(() => result.current.startEmptyVersion('MINOR'))
      queryClient.clear()

      act(() => result.current.resetAllVersions())

      await waitFor(() => expect(result.current.sessionManager.activeSessionId).toBe('v2'))
      expect(
        result.current.sessionManager.sessions.map(({ id, name, isLoaded, isDirty }) => ({
          id,
          name,
          isLoaded,
          isDirty,
        })),
      ).toEqual([
        { id: 'v2', name: 'Version 2.0.0', isLoaded: true, isDirty: false },
        { id: 'v1', name: 'Version 1.1.0', isLoaded: true, isDirty: false },
      ])
      const resetSession = sessionOf(result, 'v1')
      expect(resetSession?.isLoaded && resetSession.diagram.name).toBe('Model v1')
      expect(result.current.getVersionMetadata('v1')).toEqual({
        description: '',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.hasUnsavedVersions).toBe(false)
      expect(requestedVersionIds()).toEqual(['v2', 'v1'])
    })

    it('keeps a version created by the last save and discards its later changes', async () => {
      const { result } = await renderBothLoaded()
      act(() => result.current.startEmptyVersion('MINOR'))
      const newId = result.current.sessionManager.activeSessionId!
      act(() => {
        result.current.sessionManager.updateSessionDiagram(newId, diagram('Model', [cls('First', 'First', [])], []))
        result.current.setDescription(newId, 'New')
      })
      await act(async () => {
        await result.current.saveAllVersions()
      })
      act(() => {
        result.current.setDescription(SERVER_ID, 'Changed')
        result.current.sessionManager.updateSessionDiagram(SERVER_ID, diagram('Changed model', [], []))
      })

      act(() => result.current.resetAllVersions())

      expect(result.current.sessionManager.sessions.map(({ id }) => id)).toEqual([SERVER_ID, 'v2', 'v1'])
      expect(result.current.sessionManager.activeSessionId).toBe(SERVER_ID)
      const savedSession = sessionOf(result, SERVER_ID)
      expect(savedSession).toMatchObject({ isLoaded: true, isDirty: false })
      expect(savedSession?.isLoaded && savedSession.diagram.nodes.map(node => node.data.element.name)).toEqual([
        'First',
      ])
      expect(result.current.getVersionMetadata(SERVER_ID).description).toBe('New')
    })

    it('leaves sessions without unsaved changes as they are', async () => {
      const { result } = renderEditorHook(twoVersions)
      await respond('v2')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
      const [loadedSession, unloadedSession] = result.current.sessionManager.sessions

      act(() => result.current.resetAllVersions())

      expect(result.current.sessionManager.sessions).toEqual([loadedSession, unloadedSession])
      expect(result.current.sessionManager.sessions[0]).toBe(loadedSession)
    })
  })

  describe('save lock', () => {
    const renderLocked = async () => {
      const rendered = renderEditorHook(twoVersions)
      await respond('v2')
      await waitFor(() => expect(rendered.result.current.isActiveSessionReady).toBe(true))
      rendered.rerender({ isEnabled: true, datastructure: twoVersions, isSaveLocked: true })
      return rendered
    }

    it('protects model and status while the save is locked and frees them afterwards', async () => {
      const { result, rerender } = await renderLocked()

      expect(result.current.isSaveInProgress).toBe(true)
      expect(result.current.isModelReadOnly('v2')).toBe(true)
      expect(result.current.isStatusReadOnly('v2')).toBe(true)

      rerender({ isEnabled: true, datastructure: twoVersions, isSaveLocked: false })

      expect(result.current.isSaveInProgress).toBe(false)
      expect(result.current.isModelReadOnly('v2')).toBe(false)
      expect(result.current.isStatusReadOnly('v2')).toBe(false)
    })

    it('changes nothing while the save is locked', async () => {
      const { result } = await renderLocked()

      act(() => {
        result.current.setDescription('v2', 'Changed')
        result.current.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
        result.current.startEmptyVersion('MINOR')
      })

      expect(result.current.getVersionMetadata('v2')).toEqual({
        description: '',
        status: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      })
      expect(result.current.sessionManager.sessions.map(({ id }) => id)).toEqual(['v2', 'v1'])
      expect(result.current.hasUnsavedVersions).toBe(false)
    })

    it('removes no new tab while the save is locked', async () => {
      const { result, rerender } = renderEditorHook(twoVersions)
      await respond('v2')
      await waitFor(() => expect(result.current.isActiveSessionReady).toBe(true))
      act(() => result.current.startEmptyVersion('MINOR'))
      const newId = result.current.sessionManager.activeSessionId!
      rerender({ isEnabled: true, datastructure: twoVersions, isSaveLocked: true })

      act(() => result.current.removeNewVersion(newId))

      expect(result.current.sessionManager.sessions.some(({ id }) => id === newId)).toBe(true)
    })
  })
})
