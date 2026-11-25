import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { PublishedStructureSummary } from '@/app/services/api/published-structures/clientRequests'

import type { DatastructureDiagram } from '../types/diagram'
import { CanvasActionsProvider } from './use-canvas-actions'
import { ReadOnlyProvider } from './use-read-only'
import { StandardStructureImportProvider, useStandardStructureImport } from './use-standard-structure-import'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: Record<string, string>) =>
    values ? `${key} ${JSON.stringify(values)}` : key,
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
}))

vi.mock('@xyflow/react', () => ({
  useReactFlow: () => ({ fitView: vi.fn() }),
}))

vi.mock('./use-active-diagram', () => ({
  useActiveDiagram: () => ({ activeSessionId: 'session-1' }),
}))

const mockStructure = vi.hoisted(() => ({
  document: undefined as Record<string, unknown> | undefined,
  isError: false,
}))

vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructures: () => ({ isLoading: false, data: { data: [] } }),
  useGetPublishedStructure: ({ isEnabled }: { isEnabled?: boolean }) => ({
    data: isEnabled && mockStructure.document ? { data: mockStructure.document } : undefined,
    isPlaceholderData: false,
    isError: Boolean(isEnabled) && mockStructure.isError,
  }),
}))

const STATION: PublishedStructureSummary = {
  key: 'station',
  name: 'Station',
  urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1',
}

const STATION_DOCUMENT = {
  $ref: '#/$defs/Station',
  $defs: { Station: { type: 'object', title: 'Station', properties: { name: { type: 'string' } } } },
}

const emptyDiagram: DatastructureDiagram = {
  id: 'd1',
  name: 'D',
  nodes: [],
  edges: [],
  lastModified: new Date(),
  isDirty: false,
}

let sessionDiagram: DatastructureDiagram | null
let isMergeAccepted: boolean

const wrapper = ({ children }: { children: ReactNode }) => (
  <ReadOnlyProvider isReadOnly={false}>
    <CanvasActionsProvider
      onImportFileClick={() => {}}
      getSessionDiagram={() => sessionDiagram}
      mergeStructureIntoSession={() => isMergeAccepted}
    >
      <StandardStructureImportProvider>{children}</StandardStructureImportProvider>
    </CanvasActionsProvider>
  </ReadOnlyProvider>
)

const importStructure = async (structure: PublishedStructureSummary = STATION) => {
  const { result } = renderHook(() => useStandardStructureImport(), { wrapper })
  act(() => result.current.select(structure))
  await waitFor(() => expect(result.current.isLoading).toBe(false))
}

describe('useStandardStructureImport', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockStructure.document = STATION_DOCUMENT
    mockStructure.isError = false
    sessionDiagram = emptyDiagram
    isMergeAccepted = true
  })

  it('reports a loaded structure', async () => {
    await importStructure()

    expect(toast.success).toHaveBeenCalledWith('loaded')
  })

  it('reports a structure it cannot read', async () => {
    mockStructure.document = {
      $ref: '#/$defs/Station',
      $defs: { Station: { type: 'object', title: 'Station', properties: { when: { type: 'timestamp' } } } },
    }

    await importStructure()

    expect(toast.error).toHaveBeenCalledWith(expect.stringMatching(/^unreadable /))
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('reports any other error', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})

    await importStructure({ key: 'station', name: 'Station' })

    expect(toast.error).toHaveBeenCalledWith('error')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('reports an empty structure', async () => {
    mockStructure.document = { $defs: {} }

    await importStructure()

    expect(toast.warning).toHaveBeenCalledWith('emptyStructure')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('ends the selection without a success when the structure cannot be loaded', async () => {
    mockStructure.document = undefined
    mockStructure.isError = true

    await importStructure()

    expect(toast.success).not.toHaveBeenCalled()
  })

  it('reports a version that is no longer open', async () => {
    sessionDiagram = null

    await importStructure()

    expect(toast.warning).toHaveBeenCalledWith('targetGone')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('reports a version that refuses the structure', async () => {
    isMergeAccepted = false

    await importStructure()

    expect(toast.warning).toHaveBeenCalledWith('targetReadOnly')
    expect(toast.success).not.toHaveBeenCalled()
  })
})
