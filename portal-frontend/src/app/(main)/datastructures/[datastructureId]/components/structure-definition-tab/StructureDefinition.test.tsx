import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderToStaticMarkup } from 'react-dom/server'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { apiRequest } from '@/app/services/api/request/apiRequest'
import * as diagramFileService from '@/components/datastructure-editor/services/diagramFileService'
import { exportToJsonSchema } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import {
  type Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_TYPES,
  type DatastructureType,
  type DatastructureVersion,
  type DatastructureVersionSummary,
} from '@/types/datastructures'

import type { DatastructureVersionActions } from '../../../hooks/useDatastructureVersionActions'
import { useDatastructureEditor } from '../../hooks/useDatastructureEditor'
import { StructureDefinition } from './StructureDefinition'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: Record<string, unknown>) =>
    values ? `${key} ${JSON.stringify(values)}` : key,
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

// No sink publishes a structure.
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
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureId: DATASTRUCTURE_ID,
})

const versionOf = (id: string): DatastructureVersion => ({
  ...summaryOf(id, ''),
  version: null,
  modelName: `Model ${id}`,
  model: exportToJsonSchema(diagram(`Model ${id}`, [cls(`${id}-class`, `Class_${id}`, [])], [])),
  styles: null,
  dataStructure: { id: DATASTRUCTURE_ID, name: 'School', type: DATASTRUCTURE_TYPES.CUSTOM },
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
  canDelete: boolean
  canRelease: boolean
  isSaveLocked: boolean
  onDuplicateVersion?: (versionId: string | null) => void
}

const EditorWithHook = (props: EditorWithHookProps) => {
  const { datastructure, isPageReadOnly, canDelete, canRelease, isSaveLocked, onDuplicateVersion } = props
  const editor = useDatastructureEditor({
    datastructure,
    isEnabled: true,
    isPageReadOnly,
    canRelease,
    isSaveLocked,
  })
  latestEditor = editor
  return (
    <StructureDefinition
      editor={editor}
      datastructure={datastructure}
      isPageReadOnly={isPageReadOnly}
      canDelete={canDelete}
      canRelease={canRelease}
      versionActions={{ requestDeletion } as unknown as DatastructureVersionActions}
      onDuplicateVersion={onDuplicateVersion}
    />
  )
}

interface RenderOptions {
  isPageReadOnly?: boolean
  canDelete?: boolean
  canRelease?: boolean
  isSaveLocked?: boolean
  onDuplicateVersion?: (versionId: string | null) => void
}

const renderStructureDefinition = (datastructure = twoVersions, options: RenderOptions = {}) => {
  const {
    isPageReadOnly = false,
    canDelete = true,
    canRelease = true,
    isSaveLocked = false,
    onDuplicateVersion,
  } = options
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={queryClient}>
      <EditorWithHook
        datastructure={datastructure}
        isPageReadOnly={isPageReadOnly}
        canDelete={canDelete}
        canRelease={canRelease}
        isSaveLocked={isSaveLocked}
        onDuplicateVersion={onDuplicateVersion}
      />
    </QueryClientProvider>,
  )
}

const writeRequest = vi.fn()
const requestDeletion = vi.fn()

const lastDeletionRequest = () => requestDeletion.mock.lastCall![0]

const deleteRequests = () =>
  vi.mocked(apiRequest).mock.calls.flatMap(([{ method, endpoint }]) => (method === 'DELETE' ? [endpoint] : []))

const openTabMenu = async (tabLabel: string) => {
  const tabGroup = within(screen.getByRole('group', { name: 'versionTabs' }))
  const tab = tabGroup.getByRole('button', { name: name => name.replace(/ unsavedTab$/, '') === tabLabel })
    .parentElement as HTMLElement
  await userEvent.click(within(tab).getByRole('button', { name: /^tabActions/ }))
}

const showLoadedVersion = async () => {
  await respond('v2')
  await screen.findByText('Class_v2')
}

const draftLabel = (version: string) => `editor.newVersionTab ${JSON.stringify({ version })}`

const tabLabels = () => screen.getAllByText(/^Version /).map(element => element.textContent)

const clickStartEmpty = async () => {
  await userEvent.click(await screen.findByTestId('newVersionButton'))
  await userEvent.click(await screen.findByText('startEmpty'))
}

const startEmptyVersionInModal = async () => {
  await clickStartEmpty()
  await userEvent.click(within(await screen.findByTestId('versionSelectionModal')).getByTestId('confirmButton'))
}

const expectModalNumbers = async (major: string, minor: string) => {
  const modal = await screen.findByTestId('versionSelectionModal')
  expect(
    within(modal)
      .getByRole('radio', { name: /^major/ })
      .closest('label'),
  ).toHaveTextContent(major)
  expect(
    within(modal)
      .getByRole('radio', { name: /^minor/ })
      .closest('label'),
  ).toHaveTextContent(minor)
}

const newVersionIds = () =>
  latestEditor.sessionManager.sessions.filter(session => latestEditor.isNewVersion(session.id)).map(({ id }) => id)

const saveActiveVersion = async () => {
  const newId = latestEditor.sessionManager.activeSessionId!
  act(() => latestEditor.sessionManager.updateSessionDiagram(newId, diagram('Model', [cls('First', 'First', [])], [])))
  writeRequest.mockResolvedValue({ data: { ...versionOf('server-1'), version: '1.0.0' } })
  await act(async () => {
    await latestEditor.saveAllVersions()
  })
}

const expectCreatedWith = (versionIncrement: string) =>
  expect(writeRequest).toHaveBeenCalledWith(
    expect.objectContaining({ method: 'POST', data: expect.objectContaining({ versionIncrement }) }),
  )

describe('StructureDefinition', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    for (const versionId of Object.keys(pendingResponses)) delete pendingResponses[versionId]
    writeRequest.mockResolvedValue({ data: undefined })
    vi.mocked(apiRequest).mockImplementation(({ endpoint, method, data }) => {
      if (method !== 'GET') return writeRequest({ method, endpoint, data }) as ReturnType<typeof apiRequest>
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

    expect(screen.getByRole('button', { name: 'Version 2.0.0 unsavedTab' })).toHaveTextContent('•')
    expect(screen.getByRole('button', { name: 'Version 1.0.0' })).not.toHaveTextContent('•')
  })

  it('shows an error with a retry that loads the version again', async () => {
    renderStructureDefinition()

    await fail('v2')

    expect(await screen.findByText('errors.loadingError')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'activeSession.retry' }))
    expect(await screen.findByText('loading')).toBeInTheDocument()
    expect(screen.queryByText('errors.loadingError')).not.toBeInTheDocument()
    await respond('v2')
    expect(await screen.findByText('Class_v2')).toBeInTheDocument()
  })

  it('starts the first version from the hint when the data structure has no versions', async () => {
    renderStructureDefinition(datastructureOf([]))

    const newVersionButton = screen.getByTestId('newVersionButton')

    await userEvent.click(newVersionButton)
    await userEvent.click(await screen.findByText('startEmpty'))

    expect(await screen.findByText(draftLabel('1.0.0'))).toBeInTheDocument()
    expect(newVersionButton).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'addClass' })).toBeEnabled()
  })

  describe('version selection on "Start empty"', () => {
    it('opens the modal with the next numbers of the saved versions and starts no tab yet', async () => {
      renderStructureDefinition()

      await clickStartEmpty()

      await expectModalNumbers('3.0.0', '2.1.0')
      expect(within(screen.getByTestId('versionSelectionModal')).getByText('newVersion.startEmpty')).toBeInTheDocument()
      expect(newVersionIds()).toEqual([])
    })

    it('starts a new tab on "Create version" that is saved as the next minor', async () => {
      renderStructureDefinition()

      await startEmptyVersionInModal()

      await waitFor(() => expect(screen.queryByTestId('versionSelectionModal')).not.toBeInTheDocument())
      expect(newVersionIds()).toHaveLength(1)
      await saveActiveVersion()
      expectCreatedWith('MINOR')
    })

    it('saves the new tab as the next major when major is selected', async () => {
      renderStructureDefinition()
      await clickStartEmpty()
      const modal = await screen.findByTestId('versionSelectionModal')

      await userEvent.click(within(modal).getByRole('radio', { name: /^major/ }))
      await userEvent.click(within(modal).getByTestId('confirmButton'))

      await saveActiveVersion()
      expectCreatedWith('MAJOR')
    })

    it.each([
      { action: 'cancel', close: () => screen.getByTestId('discardButton') },
      { action: 'the close button', close: () => screen.getByRole('button', { name: 'Close' }) },
    ])('starts no tab on $action and lets the page react to clicks again', async ({ close }) => {
      renderStructureDefinition()
      await showLoadedVersion()
      await userEvent.click(screen.getByTestId('newVersionButton'))
      await screen.findByText('startEmpty')
      // A modal menu blocks the page and can keep it blocked after the dialog it opens.
      expect(document.body.style.pointerEvents).not.toBe('none')
      await userEvent.click(screen.getByText('startEmpty'))
      await screen.findByTestId('versionSelectionModal')

      await userEvent.click(close())

      await waitFor(() => expect(screen.queryByTestId('versionSelectionModal')).not.toBeInTheDocument())
      expect(newVersionIds()).toEqual([])
      expect(document.body.style.pointerEvents).not.toBe('none')
      await userEvent.click(screen.getByText('Version 1.0.0'))
      expect(latestEditor.sessionManager.activeSessionId).toBe('v1')
    })

    it('starts the first tab without the modal and saves it as the next major when no version is saved', async () => {
      renderStructureDefinition(datastructureOf([]))

      await clickStartEmpty()

      expect(screen.queryByTestId('versionSelectionModal')).not.toBeInTheDocument()
      expect(newVersionIds()).toHaveLength(1)
      await saveActiveVersion()
      expectCreatedWith('MAJOR')
    })

    it('opens the modal for a second tab when no version is saved', async () => {
      renderStructureDefinition(datastructureOf([]))
      await clickStartEmpty()

      await clickStartEmpty()

      await expectModalNumbers('2.0.0', '1.1.0')
      expect(newVersionIds()).toHaveLength(1)
    })

    it('opens the modal after the first save before the version list contains the created version', async () => {
      renderStructureDefinition(datastructureOf([]))
      await clickStartEmpty()
      await saveActiveVersion()

      await clickStartEmpty()

      await expectModalNumbers('2.0.0', '1.1.0')
    })

    it.each([
      {
        action: 'the only new tab is discarded',
        removeNewTabs: async () => {
          await openTabMenu(draftLabel('1.0.0'))
          await userEvent.click(await screen.findByText('tabMenu.discardTitle'))
          act(() => lastDeletionRequest().deleteLocally())
        },
      },
      { action: 'all versions are reset', removeNewTabs: async () => act(() => latestEditor.resetAllVersions()) },
    ])('starts a tab without the modal again after $action', async ({ removeNewTabs }) => {
      renderStructureDefinition(datastructureOf([]))
      await clickStartEmpty()
      await removeNewTabs()
      await waitFor(() => expect(newVersionIds()).toEqual([]))

      await clickStartEmpty()

      expect(screen.queryByTestId('versionSelectionModal')).not.toBeInTheDocument()
      expect(await screen.findByText(draftLabel('1.0.0'))).toBeInTheDocument()
      expect(newVersionIds()).toHaveLength(1)
    })

    it.each([
      { case: 'outside the edit mode', datastructure: twoVersions, isPageReadOnly: true },
      { case: 'outside the edit mode without versions', datastructure: datastructureOf([]), isPageReadOnly: true },
      {
        case: 'for a standard data structure',
        datastructure: datastructureOf([summaryOf('v1', '1.0.0')], DATASTRUCTURE_TYPES.STANDARD),
        isPageReadOnly: false,
      },
    ])('offers no "Start empty" $case', async ({ datastructure, isPageReadOnly }) => {
      renderStructureDefinition(datastructure, { isPageReadOnly })

      await waitFor(() =>
        expect(latestEditor.sessionManager.sessions).toHaveLength(datastructure.dataStructureVersions.length),
      )

      expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
      expect(screen.queryByText('startEmpty')).not.toBeInTheDocument()
    })
  })

  // The bottom bar of a version that cannot be changed.
  const expectOnlyCollapsingEnabled = () => {
    for (const name of ['addClass', 'addEnumeration', 'import']) {
      expect(screen.getByRole('button', { name })).toBeDisabled()
    }
    for (const name of ['collapse', 'collapseBranches']) expect(screen.getByRole('button', { name })).toBeEnabled()
  }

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
    expectOnlyCollapsingEnabled()

    await userEvent.click(screen.getByText('Version 1.0.0'))
    await respond('v1')
    await screen.findByText('Class_v1')
    expect(screen.getByRole('button', { name: 'import' })).toBeEnabled()
  })

  it('offers no new version and only a disabled import for a standard data structure', async () => {
    renderStructureDefinition(
      datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')], DATASTRUCTURE_TYPES.STANDARD),
    )
    await respond('v2')
    await screen.findByText('Class_v2')

    expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
    expectOnlyCollapsingEnabled()

    fireEvent.click(screen.getByText('Class_v2'))
    expect(await screen.findByText('readOnlyNoticeStandard')).toBeInTheDocument()
  })

  it('offers no new tab and only a disabled import outside the edit mode', async () => {
    renderStructureDefinition(twoVersions, { isPageReadOnly: true })
    await respond('v2')
    await screen.findByText('Class_v2')

    expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import' })).toBeDisabled()
  })

  it('exports a version from its tab menu with its own version number in the file name', async () => {
    const download = vi.spyOn(diagramFileService, 'downloadDiagramFile').mockImplementation(() => {})
    renderStructureDefinition()
    await showLoadedVersion()
    act(() => latestEditor.startEmptyVersion('MINOR'))

    await openTabMenu('Version 2.0.0')
    await userEvent.click(await screen.findByText('export.menuTitle'))

    expect(download).toHaveBeenCalledWith(expect.anything(), 'School-2.0.0.json')
  })

  it('shows a red delete with its subtitle below a separator in the tab menu', async () => {
    renderStructureDefinition()
    await showLoadedVersion()

    await openTabMenu('Version 2.0.0')

    expect(await screen.findByText('tabMenu.deleteSubtitle')).toBeInTheDocument()
    expect(screen.getByRole('separator')).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: /tabMenu.deleteTitle/ })).toHaveAttribute('data-variant', 'destructive')
  })

  it('requests the deletion of a saved version with its in-use flag', async () => {
    renderStructureDefinition(datastructureOf([{ ...summaryOf('v1', '1.0.0'), inUse: true }, summaryOf('v2', '2.0.0')]))
    await showLoadedVersion()

    await openTabMenu('Version 1.0.0')
    await userEvent.click(await screen.findByText('tabMenu.deleteTitle'))

    expect(requestDeletion).toHaveBeenCalledWith({ datastructureId: DATASTRUCTURE_ID, versionId: 'v1', inUse: true })
    expect(deleteRequests()).toEqual([])
  })

  it('discards a new tab locally without a request and activates its neighbour', async () => {
    renderStructureDefinition()
    await showLoadedVersion()
    act(() => latestEditor.startEmptyVersion('MINOR'))

    await openTabMenu(draftLabel('2.1.0'))
    await userEvent.click(await screen.findByText('tabMenu.discardTitle'))
    expect(lastDeletionRequest()).toMatchObject({ inUse: false, deleteLocally: expect.any(Function) })
    act(() => lastDeletionRequest().deleteLocally())

    await waitFor(() => expect(screen.queryByText(draftLabel('2.1.0'))).not.toBeInTheDocument())
    expect(deleteRequests()).toEqual([])
    expect(latestEditor.sessionManager.activeSessionId).toBe('v2')
  })

  it('labels the other new tab with the freed number after a new tab was discarded', async () => {
    renderStructureDefinition()
    await showLoadedVersion()
    act(() => latestEditor.startEmptyVersion('MINOR'))
    act(() => latestEditor.startEmptyVersion('MINOR'))

    await openTabMenu(draftLabel('2.1.0'))
    await userEvent.click(await screen.findByText('tabMenu.discardTitle'))
    expect(lastDeletionRequest()).toMatchObject({ inUse: false, deleteLocally: expect.any(Function) })
    act(() => lastDeletionRequest().deleteLocally())

    await waitFor(() => expect(screen.queryByText(draftLabel('2.2.0'))).not.toBeInTheDocument())
    expect(screen.getByText(draftLabel('2.1.0'))).toBeInTheDocument()
    act(() => latestEditor.startEmptyVersion('MINOR'))
    expect(await screen.findByText(draftLabel('2.2.0'))).toBeInTheDocument()
  })

  it('offers discard for a new tab also without the delete permission', async () => {
    renderStructureDefinition(twoVersions, { canDelete: false })
    await showLoadedVersion()
    act(() => latestEditor.startEmptyVersion('MINOR'))

    await openTabMenu(draftLabel('2.1.0'))

    expect(await screen.findByText('tabMenu.discardTitle')).toBeInTheDocument()
    expect(screen.queryByText('tabMenu.deleteTitle')).not.toBeInTheDocument()
  })

  it.each([
    ['without the permission', false, false],
    ['outside the edit mode', true, true],
  ])('offers no delete %s', async (_, isPageReadOnly, canDelete) => {
    renderStructureDefinition(twoVersions, { isPageReadOnly, canDelete })
    await showLoadedVersion()

    await openTabMenu('Version 2.0.0')

    expect(await screen.findByText('export.menuTitle')).toBeInTheDocument()
    expect(screen.queryByText('tabMenu.deleteTitle')).not.toBeInTheDocument()
  })

  it('offers no delete for a version created by the last save that the list does not contain yet', async () => {
    renderStructureDefinition()
    await showLoadedVersion()
    act(() => latestEditor.startEmptyVersion('MINOR'))
    const newId = latestEditor.sessionManager.activeSessionId!
    act(() =>
      latestEditor.sessionManager.updateSessionDiagram(newId, diagram('Model', [cls('First', 'First', [])], [])),
    )
    writeRequest.mockResolvedValue({ data: { ...versionOf('server-1'), version: '3.0.0' } })
    await act(async () => {
      await latestEditor.saveAllVersions()
    })
    expect(latestEditor.isPendingVersion('server-1')).toBe(true)

    await openTabMenu('Version 3.0.0')

    expect(await screen.findByText('export.menuTitle')).toBeInTheDocument()
    expect(screen.queryByText('tabMenu.deleteTitle')).not.toBeInTheDocument()
  })

  describe('duplication', () => {
    const onDuplicateVersion = vi.fn()

    it('duplicates the latest version from "New version" and a tab from its menu', async () => {
      renderStructureDefinition(twoVersions, { onDuplicateVersion })
      await showLoadedVersion()

      await userEvent.click(screen.getByTestId('newVersionButton'))
      await userEvent.click(await screen.findByText('duplicate'))
      expect(onDuplicateVersion).toHaveBeenLastCalledWith(null)

      await openTabMenu('Version 1.0.0')
      const items = await screen.findAllByRole('menuitem')
      expect(items[0]).toHaveTextContent('tabMenu.duplicateTitle')
      await userEvent.click(items[0])
      expect(onDuplicateVersion).toHaveBeenLastCalledWith('v1')
    })

    it('offers no duplication outside the edit mode', async () => {
      renderStructureDefinition(twoVersions, { isPageReadOnly: true, onDuplicateVersion })
      await showLoadedVersion()

      expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
      await openTabMenu('Version 2.0.0')
      expect(await screen.findByText('export.menuTitle')).toBeInTheDocument()
      expect(screen.queryByText('tabMenu.duplicateTitle')).not.toBeInTheDocument()
    })

    it('offers no duplication without the callback', async () => {
      renderStructureDefinition(twoVersions)
      await showLoadedVersion()

      await userEvent.click(screen.getByTestId('newVersionButton'))
      expect(await screen.findByText('startEmpty')).toBeInTheDocument()
      expect(screen.queryByText('duplicate')).not.toBeInTheDocument()
    })

    it('shows "New version" with only duplication for a standard data structure', async () => {
      renderStructureDefinition(
        datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0')], DATASTRUCTURE_TYPES.STANDARD),
        { onDuplicateVersion },
      )
      await showLoadedVersion()

      await userEvent.click(screen.getByTestId('newVersionButton'))

      expect(await screen.findByText('duplicate')).toBeInTheDocument()
      expect(screen.queryByText('startEmpty')).not.toBeInTheDocument()
    })

    it('offers no duplication in "New version" while no version is saved', async () => {
      renderStructureDefinition(datastructureOf([]), { onDuplicateVersion })
      await userEvent.click(await screen.findByTestId('newVersionButton'))
      await userEvent.click(await screen.findByText('startEmpty'))
      await screen.findByText(draftLabel('1.0.0'))

      await userEvent.click(screen.getByTestId('newVersionButton'))

      expect(await screen.findByText('startEmpty')).toBeInTheDocument()
      expect(screen.queryByText('duplicate')).not.toBeInTheDocument()
    })

    it('duplicates a new tab from its menu', async () => {
      renderStructureDefinition(twoVersions, { onDuplicateVersion })
      await showLoadedVersion()
      act(() => latestEditor.startEmptyVersion('MINOR'))
      const newId = latestEditor.sessionManager.activeSessionId

      await openTabMenu(draftLabel('2.1.0'))
      await userEvent.click(await screen.findByText('tabMenu.duplicateTitle'))

      expect(onDuplicateVersion).toHaveBeenLastCalledWith(newId)
    })

    it('offers no duplication of a version created by the last save that the list does not contain yet', async () => {
      renderStructureDefinition(twoVersions, { onDuplicateVersion })
      await showLoadedVersion()
      act(() => latestEditor.startEmptyVersion('MINOR'))
      const newId = latestEditor.sessionManager.activeSessionId!
      act(() =>
        latestEditor.sessionManager.updateSessionDiagram(newId, diagram('Model', [cls('First', 'First', [])], [])),
      )
      writeRequest.mockResolvedValue({ data: { ...versionOf('server-1'), version: '3.0.0' } })
      await act(async () => {
        await latestEditor.saveAllVersions()
      })

      await openTabMenu('Version 3.0.0')

      expect(await screen.findByText('export.menuTitle')).toBeInTheDocument()
      expect(screen.queryByText('tabMenu.duplicateTitle')).not.toBeInTheDocument()
    })
  })

  it('shows "New version" as the first element of the tab bar and starts an empty version on the left', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')
    const newVersionButton = screen.getByTestId('newVersionButton')
    expect(
      newVersionButton.compareDocumentPosition(screen.getByText('Version 2.0.0')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()

    await startEmptyVersionInModal()

    const newTab = await screen.findByText(draftLabel('2.1.0'))
    expect(
      newTab.compareDocumentPosition(screen.getByText('Version 2.0.0')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
    const [newSession] = latestEditor.sessionManager.sessions
    expect(latestEditor.sessionManager.activeSessionId).toBe(newSession.id)
    expect(latestEditor.isNewVersion(newSession.id)).toBe(true)
    expect(newSession.isDirty).toBe(true)
  })

  it('shows the first actions instead of the bottom bar in an empty version', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')
    expect(screen.getByTestId('bottomBar')).toBeInTheDocument()

    await startEmptyVersionInModal()

    await waitFor(() => expect(screen.queryByTestId('bottomBar')).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'addEnumeration' })).toBeEnabled()
  })

  it('labels a second new minor tab with the next minor number on the left', async () => {
    renderStructureDefinition()
    await respond('v2')
    await screen.findByText('Class_v2')

    for (let count = 0; count < 2; count++) {
      await startEmptyVersionInModal()
    }

    const secondTab = await screen.findByText(draftLabel('2.2.0'))
    expect(
      secondTab.compareDocumentPosition(screen.getByText(draftLabel('2.1.0'))) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
  })

  it('labels a new major tab with its number and counts it for the next opening of the modal', async () => {
    renderStructureDefinition()
    await clickStartEmpty()
    const modal = await screen.findByTestId('versionSelectionModal')
    await userEvent.click(within(modal).getByRole('radio', { name: /^major/ }))
    await userEvent.click(within(modal).getByTestId('confirmButton'))

    expect(await screen.findByText(draftLabel('3.0.0'))).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByTestId('versionSelectionModal')).not.toBeInTheDocument())
    await clickStartEmpty()
    const reopenedModal = await screen.findByTestId('versionSelectionModal')
    expect(
      within(reopenedModal)
        .getByRole('radio', { name: /^major/ })
        .closest('label'),
    ).toHaveTextContent('4.0.0')
    expect(
      within(reopenedModal)
        .getByRole('radio', { name: /^minor/ })
        .closest('label'),
    ).toHaveTextContent('3.1.0')
  })

  it('shows the loading state before the version tabs exist', () => {
    const queryClient = new QueryClient()
    // The first render, before the effects create the tabs.
    const markup = renderToStaticMarkup(
      <QueryClientProvider client={queryClient}>
        <EditorWithHook datastructure={twoVersions} isPageReadOnly={false} canDelete canRelease isSaveLocked={false} />
      </QueryClientProvider>,
    )

    expect(markup).not.toContain('noVersionsState')
    expect(markup).toContain('loading')
  })

  it('offers "New version" also without versions', () => {
    renderStructureDefinition(datastructureOf([]))

    expect(screen.getByTestId('newVersionButton')).toBeInTheDocument()
  })

  it('disables import, "New version" and delete while the versions are saved and still switches tabs', async () => {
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
    expect(screen.getByRole('button', { name: 'import' })).toBeDisabled()
    await openTabMenu('Version 2.0.0')
    expect(await screen.findByRole('menuitem', { name: /tabMenu.deleteTitle/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    )

    await userEvent.keyboard('{Escape}')
    await userEvent.click(screen.getByRole('button', { name: 'Version 1.0.0' }))
    expect(latestEditor.sessionManager.activeSessionId).toBe('v1')
  })

  it('makes the editor read-only while the save is locked without hiding anything and still switches tabs', async () => {
    renderStructureDefinition(twoVersions, { isSaveLocked: true })
    await showLoadedVersion()

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
    expect(screen.getByRole('button', { name: 'import' })).toBeDisabled()
    expect(screen.getByTestId('versionInfoSection')).toBeInTheDocument()
    // The properties panel shows its read-only badge.
    expect(screen.getByText('readOnly')).toBeInTheDocument()
    await openTabMenu('Version 2.0.0')
    expect(await screen.findByRole('menuitem', { name: /tabMenu.deleteTitle/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    )

    await userEvent.keyboard('{Escape}')
    await userEvent.click(screen.getByRole('button', { name: 'Version 1.0.0' }))
    expect(latestEditor.sessionManager.activeSessionId).toBe('v1')
  })

  describe('version information', () => {
    const releasedVersions = (inUseByReleased = false) =>
      datastructureOf([
        { ...summaryOf('v1', '1.0.0'), description: 'First' },
        {
          ...summaryOf('v2', '2.0.0'),
          description: 'Second',
          dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.AVAILABLE,
          inUseByReleased,
        },
      ])

    const panel = () => within(screen.getByTestId('versionInfoSection'))

    it('shows the information of the active version and follows a tab switch', async () => {
      renderStructureDefinition(releasedVersions())
      await showLoadedVersion()
      expect(panel().getByText('2.0.0')).toBeInTheDocument()
      expect(panel().getByRole('textbox')).toHaveValue('Second')

      await userEvent.click(screen.getByRole('button', { name: 'Version 1.0.0' }))
      await respond('v1')

      await waitFor(() => expect(panel().getByText('1.0.0')).toBeInTheDocument())
      expect(panel().getByRole('textbox')).toHaveValue('First')
    })

    it('shows no origin for a version without one', async () => {
      renderStructureDefinition(releasedVersions())
      await showLoadedVersion()

      expect(panel().getByText('2.0.0')).toBeInTheDocument()
      expect(panel().queryByTestId('versionOrigin')).not.toBeInTheDocument()
    })

    it('shows the missing description at the field after a failed save', async () => {
      renderStructureDefinition()
      await showLoadedVersion()
      act(() => latestEditor.setStatus('v2', DATASTRUCTURE_STATUS_TYPES.AVAILABLE))

      await act(async () => void (await latestEditor.saveAllVersions()))

      expect(panel().getByRole('textbox')).toHaveAccessibleDescription('errors.descriptionRequired')
      fireEvent.change(panel().getByRole('textbox'), { target: { value: 'Changed' } })
      expect(panel().getByRole('textbox')).not.toHaveAccessibleDescription()
    })

    it('locks the description while the version loads, for a released version and while the save is locked', async () => {
      const { unmount } = renderStructureDefinition(releasedVersions())
      expect(panel().getByRole('textbox')).toBeDisabled()
      await showLoadedVersion()
      expect(panel().getByRole('textbox')).toBeDisabled()
      unmount()

      renderStructureDefinition(twoVersions, { isSaveLocked: true })
      await showLoadedVersion()
      expect(panel().getByRole('textbox')).toBeDisabled()
    })

    it('locks the status of a draft while the version loads and while the save is locked', async () => {
      const { unmount } = renderStructureDefinition()
      expect(panel().queryByTestId('statusDropdown')).not.toBeInTheDocument()
      await showLoadedVersion()
      expect(panel().getByTestId('statusDropdown')).toBeEnabled()
      unmount()

      renderStructureDefinition(twoVersions, { isSaveLocked: true })
      await showLoadedVersion()
      expect(panel().queryByTestId('statusDropdown')).not.toBeInTheDocument()
      expect(panel().getByTestId('statusBadge')).toBeInTheDocument()
    })

    it('lets the description of a loaded draft be changed', async () => {
      renderStructureDefinition()
      await showLoadedVersion()

      fireEvent.change(panel().getByRole('textbox'), { target: { value: 'Changed' } })

      expect(latestEditor.getVersionMetadata('v2').description).toBe('Changed')
    })

    it('lets the status of a released version go back to draft only with the release permission', async () => {
      const { unmount } = renderStructureDefinition(releasedVersions())
      await showLoadedVersion()
      expect(panel().getByTestId('statusDropdown')).toBeEnabled()
      unmount()

      renderStructureDefinition(releasedVersions(), { canRelease: false })
      await showLoadedVersion()
      expect(panel().queryByTestId('statusDropdown')).not.toBeInTheDocument()
      expect(panel().getByTestId('statusBadge')).toBeInTheDocument()
    })

    it('explains instead of setting a version that a released element uses back to draft', async () => {
      renderStructureDefinition(releasedVersions(true))
      await showLoadedVersion()

      await userEvent.click(panel().getByTestId('statusDropdown'))
      await userEvent.click(await screen.findByTestId('statusOption-draft'))

      expect(await screen.findByText('draftBlockedModal.title')).toBeInTheDocument()
      expect(latestEditor.getVersionMetadata('v2').status).toBe(DATASTRUCTURE_STATUS_TYPES.AVAILABLE)
    })
  })
})
