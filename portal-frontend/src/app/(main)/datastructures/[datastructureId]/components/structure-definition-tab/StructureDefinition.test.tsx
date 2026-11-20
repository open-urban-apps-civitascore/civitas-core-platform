import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { apiRequest } from '@/app/services/api/request/apiRequest'
import * as diagramFileService from '@/components/datastructure-editor/services/diagramFileService'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_VERSION_SOURCE,
  type DatastructureVersion,
  type DatastructureVersionSummary,
} from '@/types/datastructures'

import { useDatastructureEditor } from '../../hooks/useDatastructureEditor'
import { StructureDefinition } from './StructureDefinition'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: Record<string, unknown>) =>
    values ? `${key} ${JSON.stringify(values)}` : key,
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructures: () => ({ isLoading: false, data: { data: [] } }),
  useGetPublishedStructure: () => ({ data: undefined, isPlaceholderData: false, isError: false }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
}))

const DATASTRUCTURE_ID = 'ds-1'

const summaryOf = (id: string, version: string): DatastructureVersionSummary => ({
  id,
  version,
  description: null,
  dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
  dataStructureVersionSource: DATASTRUCTURE_VERSION_SOURCE.OWN,
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureId: DATASTRUCTURE_ID,
})

const versionOf = (id: string): DatastructureVersion => ({
  ...summaryOf(id, ''),
  version: null,
  modelName: `Model ${id}`,
  model: null,
  styles: diagram(`Model ${id}`, [cls(`${id}-class`, `Class_${id}`, [])], []),
  dataStructure: { id: DATASTRUCTURE_ID, name: 'School' },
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

const pendingResponses: Record<string, { resolve: () => void; reject: () => void }[]> = {}

const respond = async (versionId: string) => {
  await waitFor(() => expect(pendingResponses[versionId]?.length).toBeGreaterThan(0))
  await act(async () => pendingResponses[versionId].shift()!.resolve())
}

const fail = async (versionId: string) => {
  await waitFor(() => expect(pendingResponses[versionId]?.length).toBeGreaterThan(0))
  await act(async () => pendingResponses[versionId].shift()!.reject())
}

let latestEditor: ReturnType<typeof useDatastructureEditor>

interface EditorWithHookProps {
  datastructure: Datastructure
  isPageReadOnly: boolean
}

const EditorWithHook = (props: EditorWithHookProps) => {
  const { datastructure, isPageReadOnly } = props
  const editor = useDatastructureEditor({ datastructure, isEnabled: true, isPageReadOnly, canRelease: true })
  latestEditor = editor
  return <StructureDefinition editor={editor} datastructure={datastructure} isPageReadOnly={isPageReadOnly} />
}

const renderStructureDefinition = (datastructure = twoVersions, isPageReadOnly = false) => {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={queryClient}>
      <EditorWithHook datastructure={datastructure} isPageReadOnly={isPageReadOnly} />
    </QueryClientProvider>,
  )
}

const tabLabels = () => screen.getAllByText(/^Version /).map(element => element.textContent)

describe('StructureDefinition', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    for (const versionId of Object.keys(pendingResponses)) delete pendingResponses[versionId]
    vi.mocked(apiRequest).mockImplementation(({ endpoint }) => {
      const versionId = endpoint.split('/').at(-1)!
      return new Promise((resolve, reject) => {
        pendingResponses[versionId] = [
          ...(pendingResponses[versionId] ?? []),
          { resolve: () => resolve({ data: versionOf(versionId) }), reject: () => reject(new Error('failed')) },
        ]
      }) as ReturnType<typeof apiRequest>
    })
  })

  it('shows one tab per version in the order of the hook and a spinner while the active one loads', async () => {
    renderStructureDefinition()

    await waitFor(() => expect(tabLabels()).toEqual(['Version 2.0.0', 'Version 1.0.0']))
    expect(screen.getByText('loading')).toBeInTheDocument()
    expect(screen.queryByText('Class_v2')).not.toBeInTheDocument()
  })

  it('shows the canvas of the active version once it is loaded', async () => {
    renderStructureDefinition()

    await respond('v2')

    expect(await screen.findByText('Class_v2')).toBeInTheDocument()
    expect(screen.queryByText('loading')).not.toBeInTheDocument()
  })

  it('switches the canvas on a tab click and never shows the previous version under the new tab', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')

    await userEvent.click(screen.getByText('Version 1.0.0'))

    expect(screen.queryByText('Class_v2')).not.toBeInTheDocument()
    expect(screen.getByText('loading')).toBeInTheDocument()
    await respond('v1')
    expect(await screen.findByText('Class_v1')).toBeInTheDocument()
  })

  it('marks a version with unsaved changes', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')

    act(() => latestEditor.setDescription('v2', 'Changed'))

    expect(screen.getByText('Version 2.0.0').parentElement).toHaveTextContent('•')
    expect(screen.getByText('Version 1.0.0').parentElement).not.toHaveTextContent('•')
  })

  it('shows an error with a retry that loads the version again', async () => {
    renderStructureDefinition()

    await fail('v2')

    expect(await screen.findByText('errors.loadingError')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'retry' }))
    expect(await screen.findByText('loading')).toBeInTheDocument()
    expect(screen.queryByText('errors.loadingError')).not.toBeInTheDocument()
    await respond('v2')
    expect(await screen.findByText('Class_v2')).toBeInTheDocument()
  })

  it('shows a hint when the data structure has no versions', () => {
    renderStructureDefinition(datastructureOf([]))

    expect(screen.getByText('noVersions')).toBeInTheDocument()
  })

  it('protects only the tab of a released version and still offers a new tab', async () => {
    renderStructureDefinition(
      datastructureOf([
        summaryOf('v1', '1.0.0'),
        { ...summaryOf('v2', '2.0.0'), dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE },
      ]),
    )
    await respond('v2')
    await screen.findByText('Class_v2')

    expect(screen.getByTestId('newVersionButton')).toBeEnabled()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()

    await userEvent.click(screen.getByText('Version 1.0.0'))
    await respond('v1')
    await screen.findByText('Class_v1')
    expect(screen.getByRole('button', { name: 'import.title' })).toBeEnabled()
  })

  it('offers no new tab and only a disabled import outside the edit mode', async () => {
    renderStructureDefinition(twoVersions, true)
    await respond('v2')
    await screen.findByText('Class_v2')

    expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('exports the active version with its version number in the file name', async () => {
    const download = vi.spyOn(diagramFileService, 'downloadDiagramFile').mockImplementation(() => {})
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')

    await userEvent.click(screen.getByRole('button', { name: 'export.title' }))

    expect(download).toHaveBeenCalledWith(expect.anything(), expect.stringContaining('2.0.0'))
  })

  it('shows "New version" as the first element of the tab bar and starts an empty version on the left', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')
    const newVersionButton = screen.getByTestId('newVersionButton')
    expect(
      newVersionButton.compareDocumentPosition(screen.getByText('Version 2.0.0')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()

    await userEvent.click(newVersionButton)
    await userEvent.click(await screen.findByText('startEmpty'))

    const newTab = await screen.findByText('editor.newVersionTab')
    expect(
      newTab.compareDocumentPosition(screen.getByText('Version 2.0.0')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
    const [newSession] = latestEditor.sessionManager.sessions
    expect(latestEditor.sessionManager.activeSessionId).toBe(newSession.id)
    expect(latestEditor.isNewVersion(newSession.id)).toBe(true)
    expect(newSession.isDirty).toBe(true)
  })

  it('names a second new tab "New version 2"', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')

    for (let count = 0; count < 2; count++) {
      await userEvent.click(screen.getByTestId('newVersionButton'))
      await userEvent.click(await screen.findByText('startEmpty'))
    }

    const secondTab = await screen.findByText('editor.newVersionTabNumbered {"number":2}')
    expect(
      secondTab.compareDocumentPosition(screen.getByText('editor.newVersionTab')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
  })

  it('offers "New version" also without versions', () => {
    renderStructureDefinition(datastructureOf([]))

    expect(screen.getByTestId('newVersionButton')).toBeInTheDocument()
  })

  it('disables "New version" while the versions are saved', async () => {
    vi.mocked(apiRequest).mockImplementation(({ endpoint, method }) => {
      if (method !== 'GET') return new Promise(() => {}) as ReturnType<typeof apiRequest>
      const versionId = endpoint.split('/').at(-1)!
      return Promise.resolve({ data: versionOf(versionId) }) as ReturnType<typeof apiRequest>
    })
    renderStructureDefinition()
    await screen.findByText('Class_v2')
    act(() => latestEditor.setDescription('v2', 'Changed'))

    act(() => {
      void latestEditor.saveAllVersions()
    })

    await waitFor(() => expect(screen.getByTestId('newVersionButton')).toBeDisabled())
  })
})
