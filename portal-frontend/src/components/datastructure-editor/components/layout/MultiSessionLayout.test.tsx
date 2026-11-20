import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ReactNode } from 'react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import * as diagramFileService from '../../services/diagramFileService'
import { DiagramImportError } from '../../services/diagramFileService'
import { SchemaExportError } from '../../services/jsonSchemaExportService'
import type { DatastructureDiagram, DatastructureNode } from '../../types/diagram'
import type { DiagramSession, RemoveTabAction, UseMultiSessionReturn } from '../../types/session'
import { MultiSessionLayout } from './MultiSessionLayout'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('sonner', () => ({
  toast: {
    success: vi.fn(),
    error: vi.fn(),
    warning: vi.fn(),
  },
}))

vi.mock('../canvas/DatastructureCanvas', () => ({
  DatastructureCanvas: () => <div data-testid="datastructure-canvas" />,
}))

vi.mock('../inspector/PropertyInspector', () => ({
  PropertyInspector: () => <div data-testid="property-inspector" />,
}))

vi.mock('../palette/ElementPalette', () => ({
  ElementPalette: () => <div data-testid="element-palette" />,
}))

vi.mock('../tabs/Toolbar', () => ({
  Toolbar: () => <div data-testid="toolbar" />,
}))

const publishedStructure = vi.hoisted(() => ({ document: undefined as Record<string, unknown> | undefined }))

vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructures: () => ({
    isLoading: false,
    data: {
      data: [
        {
          sink: 'FROST',
          structures: [
            {
              key: 'thing-tree',
              name: 'ThingTree',
              urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
            },
          ],
        },
      ],
    },
  }),
  useGetPublishedStructure: () => ({
    data: publishedStructure.document ? { data: publishedStructure.document } : undefined,
    isPlaceholderData: false,
    isError: false,
  }),
}))

const queryClient = new QueryClient({
  defaultOptions: {
    queries: { retry: false },
    mutations: { retry: false },
  },
})

const createSampleNode = (id: string, name: string): DatastructureNode => ({
  id,
  type: 'class',
  position: { x: 100, y: 100 },
  data: {
    element: {
      id,
      name,
      type: 'class',
      attributes: [],
      operations: [],
    },
    label: name,
  },
})

const createMockDiagram = (nodes: DatastructureNode[] = [], name = 'TestDiagram'): DatastructureDiagram => ({
  id: 'diagram-1',
  name,
  nodes,
  edges: [],
  lastModified: new Date(),
  isDirty: false,
})

const createMockSession = (diagram: DatastructureDiagram): DiagramSession => ({
  id: 'session-1',
  name: diagram.name,
  isLoaded: true,
  diagram,
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(),
  created: new Date(),
})

interface RenderLayoutOptions {
  diagram?: DatastructureDiagram
  isReadOnly?: boolean
  canExportDiagram?: boolean
  hasDatastructureId?: boolean
  toolbarContent?: ReactNode
  isActiveSessionReadOnly?: boolean
  onStartEmptyVersion?: () => void
}

const renderLayout = (options: RenderLayoutOptions = {}) => {
  const {
    diagram = createMockDiagram(),
    isReadOnly = false,
    canExportDiagram,
    hasDatastructureId = true,
    toolbarContent,
    isActiveSessionReadOnly,
    onStartEmptyVersion,
  } = options
  const session = createMockSession(diagram)
  let currentSession = session
  const mockSessionManager = {
    sessions: [session],
    activeSessionId: session.id,
    activeSession: session,
    createSession: vi.fn(),
    closeSession: vi.fn(),
    setSession: vi.fn((_id, updated) => {
      currentSession = updated
      mockSessionManager.activeSession = updated
      mockSessionManager.sessions = [updated]
    }),
    switchToSession: vi.fn(),
    updateSessionName: vi.fn(),
    updateSessionDiagram: vi.fn(),
    markSessionDirty: vi.fn(),
    markSessionClean: vi.fn(),
    markFieldClean: vi.fn(),
    getActiveSession: vi.fn(() => currentSession),
    getLoadedActiveSession: vi.fn(() => currentSession),
    getAllSessions: vi.fn(() => [currentSession]),
  }

  const utils = render(
    <QueryClientProvider client={queryClient}>
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <MultiSessionLayout
          externalSessionManager={mockSessionManager as unknown as UseMultiSessionReturn}
          isMultiSessionMode={false}
          toolbarContent={toolbarContent}
          isActiveSessionReadOnly={isActiveSessionReadOnly}
          onStartEmptyVersion={onStartEmptyVersion}
          canExportDiagram={canExportDiagram}
          dataStructureName="School"
          versionName="v1"
          datastructureId={hasDatastructureId ? '12345' : undefined}
        />
      </ReadOnlyProvider>
    </QueryClientProvider>,
  )

  return { ...utils, mockSessionManager }
}

const openFileDialog = async () => {
  const user = userEvent.setup()
  await user.click(screen.getByRole('button', { name: 'import.title' }))
  await user.click(await screen.findByText('import.fromFile'))
}

describe('MultiSessionLayout Import', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('triggers file picker click when the file is chosen in the Import menu', async () => {
    const user = userEvent.setup()
    renderLayout()

    const fileInput = screen.getByTestId('diagram-file-input') as HTMLInputElement
    const clickSpy = vi.spyOn(fileInput, 'click')

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    expect(clickSpy).toHaveBeenCalledTimes(1)
  })

  it('shows error toast when importing a file that fails validation', async () => {
    vi.spyOn(diagramFileService, 'readImportFile').mockRejectedValueOnce(
      new DiagramImportError('INVALID_JSON', 'Not JSON'),
    )

    renderLayout()

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'bad.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(toast.error).toHaveBeenCalledWith('import.errors.INVALID_JSON')
    })
  })

  it('imports directly without modal when the canvas has no existing nodes', async () => {
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'Untitled Diagram') })

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'valid.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({
          diagram: imported,
          name: 'ImportedModel',
          isDirty: true,
          dirtyFields: new Set(['model', 'modelName']),
        }),
      )
      expect(toast.success).toHaveBeenCalledWith('import.success')
    })
    expect(screen.queryByText('import.overwriteModal.title')).not.toBeInTheDocument()
  })

  it('preserves existing custom session name on import without marking modelName dirty', async () => {
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'MyCustomStructure') })

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'valid.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({
          diagram: imported,
          name: 'MyCustomStructure',
          isDirty: true,
          dirtyFields: new Set(['model']),
        }),
      )
      expect(toast.success).toHaveBeenCalledWith('import.success')
    })
  })

  it('opens overwrite confirmation modal when canvas has existing nodes', async () => {
    const existingNode = createSampleNode('node-existing', 'ExistingClass')
    const imported = createMockDiagram([createSampleNode('node-imported', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([existingNode], 'Untitled Diagram') })

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'valid.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
    })
    expect(mockSessionManager.setSession).not.toHaveBeenCalled()

    // Clicking cancel leaves the canvas untouched
    fireEvent.click(screen.getByTestId('discardButton'))
    expect(mockSessionManager.setSession).not.toHaveBeenCalled()
    expect(screen.queryByText('import.overwriteModal.title')).not.toBeInTheDocument()
  })

  it('replaces diagram and sets session dirty when confirming overwrite modal', async () => {
    const existingNode = createSampleNode('node-existing', 'ExistingClass')
    const imported = createMockDiagram([createSampleNode('node-imported', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([existingNode], 'Untitled Diagram') })

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'valid.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
    })

    fireEvent.click(screen.getByTestId('confirmButton'))

    expect(mockSessionManager.setSession).toHaveBeenCalledWith(
      'session-1',
      expect.objectContaining({
        diagram: imported,
        name: 'ImportedModel',
        isDirty: true,
        dirtyFields: new Set(['model', 'modelName']),
      }),
    )
    expect(toast.success).toHaveBeenCalledWith('import.success')
    expect(screen.queryByText('import.overwriteModal.title')).not.toBeInTheDocument()
  })

  it('keeps the other unsaved fields of the session when a file replaces the diagram', async () => {
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })
    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'MyCustomStructure') })
    mockSessionManager.sessions[0].dirtyFields = new Set(['description', 'status'])

    await openFileDialog()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'valid.json', { type: 'application/json' })] },
    })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({ dirtyFields: new Set(['description', 'status', 'model']) }),
      )
    })
  })

  it('adds the classes of the file beside the existing ones when choosing add', async () => {
    const existingNode = createSampleNode('node-existing', 'ExistingClass')
    const pins = [
      {
        urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
        name: 'ThingTree',
      },
    ]
    const document = {
      $ref: '#/$defs/Station',
      $defs: { Station: { type: 'object', title: 'Station', properties: { name: { type: 'string' } } } },
    }
    const imported = { ...createMockDiagram([], 'Stations'), importedStructures: pins }
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([existingNode], 'Untitled Diagram') })

    await openFileDialog()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'stations.json', { type: 'application/json' })] },
    })
    await waitFor(() => {
      expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
    })

    fireEvent.click(screen.getByTestId('addButton'))

    const [, updated] = mockSessionManager.setSession.mock.calls[0]
    expect(updated.diagram.nodes.map((node: DatastructureNode) => node.data.element.name)).toEqual([
      'ExistingClass',
      'Station',
    ])
    expect(updated.diagram.importedStructures).toEqual(pins)
    expect(updated.dirtyFields.has('model')).toBe(true)
    expect(toast.success).toHaveBeenCalledWith('import.added')
  })
})

describe('MultiSessionLayout export from the tab menu', () => {
  const loadedSession = (id: string, name: string): DiagramSession => ({
    ...createMockSession(createMockDiagram([], `Model ${id}`)),
    id,
    name,
  })

  interface RenderTabsOptions {
    getVersionName?: (sessionId: string) => string | null
    canExportDiagram?: boolean
    datastructureId?: string
    isReadOnly?: boolean
    isActiveSessionReadOnly?: boolean
    getRemoveAction?: (sessionId: string) => RemoveTabAction | null
  }

  const renderTabs = (options: RenderTabsOptions = {}) => {
    const {
      getVersionName,
      canExportDiagram,
      datastructureId = '12345',
      isReadOnly = false,
      isActiveSessionReadOnly,
      getRemoveAction,
    } = options
    const sessions = [loadedSession('v2', 'Version 2.0.0'), loadedSession('draft', 'Draft')]
    const sessionManager = {
      sessions,
      activeSessionId: 'v2',
      activeSession: sessions[0],
      getActiveSession: vi.fn(() => sessions[0]),
      getLoadedActiveSession: vi.fn(() => sessions[0]),
      updateSessionDiagram: vi.fn(),
      markSessionDirty: vi.fn(),
      markFieldClean: vi.fn(),
    } as unknown as UseMultiSessionReturn

    render(
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <MultiSessionLayout
            externalSessionManager={sessionManager}
            isMultiSessionMode={true}
            dataStructureName="School"
            versionName="2.0.0"
            getVersionName={getVersionName}
            canExportDiagram={canExportDiagram}
            datastructureId={datastructureId}
            isActiveSessionReadOnly={isActiveSessionReadOnly}
            getRemoveAction={getRemoveAction}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>,
    )
  }

  const exportTab = async (tabIndex: number) => {
    const user = userEvent.setup()
    await user.click(screen.getAllByRole('button', { name: 'tabActions' })[tabIndex])
    await user.click(await screen.findByText('export.menuTitle'))
  }

  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('offers no export without a data structure id', () => {
    renderTabs({ datastructureId: '' })
    expect(screen.queryByRole('button', { name: 'tabActions' })).not.toBeInTheDocument()
  })

  it('offers no export when export is not allowed', () => {
    renderTabs({ canExportDiagram: false })

    expect(screen.queryByRole('button', { name: 'tabActions' })).not.toBeInTheDocument()
  })

  it('exports the diagram of an inactive tab named after its version', async () => {
    const buildExportSpy = vi.spyOn(diagramFileService, 'buildDiagramExport').mockReturnValueOnce({ test: true })
    const downloadSpy = vi.spyOn(diagramFileService, 'downloadDiagramFile').mockImplementation(() => {})
    renderTabs({ getVersionName: id => (id === 'v2' ? '2.0.0' : null) })

    await exportTab(1)

    expect(buildExportSpy).toHaveBeenCalledWith(expect.objectContaining({ name: 'Model draft' }))
    expect(downloadSpy).toHaveBeenCalledWith({ test: true }, 'School-draft.json')
    expect(toast.success).toHaveBeenCalledWith('export.success')
  })

  it('uses the version name of the editor without a version name per tab', async () => {
    vi.spyOn(diagramFileService, 'buildDiagramExport').mockReturnValueOnce({ test: true })
    const downloadSpy = vi.spyOn(diagramFileService, 'downloadDiagramFile').mockImplementation(() => {})
    renderTabs()

    await exportTab(1)

    expect(downloadSpy).toHaveBeenCalledWith({ test: true }, 'School-2.0.0.json')
  })

  it.each([
    ['only the active session is read-only', { isActiveSessionReadOnly: true }, false],
    ['the page is read-only', { isReadOnly: true }, true],
  ])('disables the remove entry only when the page is read-only: %s', async (_, readOnlyOptions, isDisabled) => {
    const user = userEvent.setup()
    renderTabs({ ...readOnlyOptions, getRemoveAction: () => ({ kind: 'delete', onSelect: vi.fn() }) })

    await user.click(screen.getAllByRole('button', { name: 'tabActions' })[1])

    const removeEntry = await screen.findByRole('menuitem', { name: /tabMenu.deleteTitle/ })
    expect(removeEntry.getAttribute('aria-disabled') === 'true').toBe(isDisabled)
  })

  it('shows an error toast when the diagram has no single root', async () => {
    vi.spyOn(diagramFileService, 'buildDiagramExport').mockImplementationOnce(() => {
      throw new SchemaExportError({ code: 'noRoot' })
    })
    renderTabs()

    await exportTab(0)

    expect(toast.error).toHaveBeenCalledWith('rootValidation.noRoot')
  })
})

describe('MultiSessionLayout Toolbar', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('hides the toolbar when it has nothing to show', () => {
    renderLayout({ isReadOnly: true })
    expect(screen.queryByTestId('toolbar')).not.toBeInTheDocument()
  })

  it('shows the toolbar when only toolbar content is given', () => {
    renderLayout({ isReadOnly: true, toolbarContent: <span>Test info</span> })
    expect(screen.getByTestId('toolbar')).toBeInTheDocument()
  })
})

describe('MultiSessionLayout canvas and property inspector', () => {
  it('renders canvas and property inspector for a loaded active session', () => {
    renderLayout()

    expect(screen.getByTestId('datastructure-canvas')).toBeInTheDocument()
    expect(screen.getByTestId('property-inspector')).toBeInTheDocument()
  })

  it('renders no canvas and no property inspector for an unloaded active session', () => {
    const unloadedSession: DiagramSession = {
      id: 'version-1',
      name: 'Version 1.0.0',
      isLoaded: false,
      isDirty: false,
      dirtyFields: new Set(),
      lastModified: new Date(),
      created: new Date(),
    }
    const sessionManager = {
      sessions: [unloadedSession],
      activeSessionId: unloadedSession.id,
      activeSession: unloadedSession,
      getActiveSession: vi.fn(() => unloadedSession),
      getLoadedActiveSession: vi.fn(() => null),
      updateSessionDiagram: vi.fn(),
      markSessionDirty: vi.fn(),
      markFieldClean: vi.fn(),
    } as unknown as UseMultiSessionReturn

    render(
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={false}>
          <MultiSessionLayout
            externalSessionManager={sessionManager}
            isMultiSessionMode={true}
            datastructureId="12345"
          />
        </ReadOnlyProvider>
      </QueryClientProvider>,
    )

    expect(screen.getByText('Version 1.0.0')).toBeInTheDocument()
    expect(screen.queryByTestId('datastructure-canvas')).not.toBeInTheDocument()
    expect(screen.queryByTestId('property-inspector')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('keeps "New version" enabled when only the active session is read-only', () => {
    renderLayout({ isActiveSessionReadOnly: true, onStartEmptyVersion: vi.fn() })

    expect(screen.getByTestId('newVersionButton')).toBeEnabled()
  })

  it.each([
    ['the page', { isReadOnly: true }],
    ['the active session', { isActiveSessionReadOnly: true }],
  ])('keeps palette, property panel and import visible when %s is read-only', (_, readOnlyOptions) => {
    renderLayout(readOnlyOptions)

    expect(screen.getByTestId('element-palette')).toBeInTheDocument()
    expect(screen.getByTestId('property-inspector')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('disables "New version" when the page is read-only', () => {
    renderLayout({ isReadOnly: true, onStartEmptyVersion: vi.fn() })

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
  })

  it('renders the canvas fallback instead of canvas and property inspector and keeps the tabs', () => {
    const session = { ...createMockSession(createMockDiagram()), name: 'Version 1.0.0' }
    const sessionManager = {
      sessions: [session],
      activeSessionId: session.id,
      activeSession: session,
      getActiveSession: vi.fn(() => session),
      getLoadedActiveSession: vi.fn(() => session),
      updateSessionDiagram: vi.fn(),
      markSessionDirty: vi.fn(),
      markFieldClean: vi.fn(),
    } as unknown as UseMultiSessionReturn

    render(
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={false}>
          <MultiSessionLayout
            externalSessionManager={sessionManager}
            isMultiSessionMode={true}
            canvasFallback={<p>Fallback</p>}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>,
    )

    expect(screen.getByText('Fallback')).toBeInTheDocument()
    expect(screen.getByText('Version 1.0.0')).toBeInTheDocument()
    expect(screen.queryByTestId('datastructure-canvas')).not.toBeInTheDocument()
    expect(screen.queryByTestId('property-inspector')).not.toBeInTheDocument()
  })
})

describe('MultiSessionLayout import after a tab switch', () => {
  const STATION_DOCUMENT = {
    $ref: '#/$defs/Station',
    $defs: { Station: { type: 'object', title: 'Station', properties: { name: { type: 'string' } } } },
  }

  const createLoadedSession = (id: string): DiagramSession => ({
    ...createMockSession(createMockDiagram([], `Model ${id}`)),
    id,
    name: `Tab ${id}`,
  })

  const createUnloadedSession = (id: string): DiagramSession => ({
    id,
    name: `Tab ${id}`,
    isLoaded: false,
    isDirty: false,
    dirtyFields: new Set(),
    lastModified: new Date(),
    created: new Date(),
  })

  const createSwitchableSessionManager = (sessions: DiagramSession[], activeSessionId: string) => {
    const findActive = () => manager.sessions.find(session => session.id === manager.activeSessionId) ?? null
    const manager = {
      sessions,
      activeSessionId,
      get activeSession() {
        return findActive()
      },
      getActiveSession: vi.fn(() => findActive()),
      getLoadedActiveSession: vi.fn(() => {
        const active = findActive()
        return active?.isLoaded ? active : null
      }),
      setSession: vi.fn(),
      switchToSession: vi.fn(),
      updateSessionName: vi.fn(),
      updateSessionDiagram: vi.fn(),
      markSessionDirty: vi.fn(),
      markSessionClean: vi.fn(),
      markFieldClean: vi.fn(),
      getAllSessions: vi.fn(() => manager.sessions),
    }
    return manager
  }

  type SwitchableSessionManager = ReturnType<typeof createSwitchableSessionManager>

  const renderWithManager = (manager: SwitchableSessionManager) => {
    let isReadOnly = false
    const renderElement = () => (
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <MultiSessionLayout
            externalSessionManager={{ ...manager } as unknown as UseMultiSessionReturn}
            isMultiSessionMode={true}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>
    )
    const utils = render(renderElement())
    const rerenderLayout = (isNextReadOnly = isReadOnly) => {
      isReadOnly = isNextReadOnly
      utils.rerender(renderElement())
    }
    return { ...utils, rerenderLayout }
  }

  const selectThingTree = async (user: ReturnType<typeof userEvent.setup>) => {
    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.standard'))
    ;(await screen.findByText('FROST')).focus()
    await user.keyboard('{ArrowRight}')
    ;(await screen.findByText('ThingTree')).focus()
    await user.keyboard('{Enter}')
  }

  beforeEach(() => {
    vi.clearAllMocks()
    publishedStructure.document = undefined
  })

  it('writes a standard structure into the session it was selected in', async () => {
    const user = userEvent.setup()
    const manager = createSwitchableSessionManager([createLoadedSession('s1'), createLoadedSession('s2')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await selectThingTree(user)
    manager.activeSessionId = 's2'
    publishedStructure.document = STATION_DOCUMENT
    rerenderLayout()

    expect(manager.updateSessionDiagram).toHaveBeenCalledTimes(1)
    const [sessionId, diagram] = manager.updateSessionDiagram.mock.calls[0]
    expect(sessionId).toBe('s1')
    expect(diagram.nodes.map((node: DatastructureNode) => node.data.element.name)).toEqual(['Station'])
    expect(manager.markSessionDirty).toHaveBeenCalledWith('s1', 'model')
    expect(toast.success).toHaveBeenCalledWith('loaded')
  })

  it.each([
    ['removed', [createLoadedSession('s2')]],
    ['no longer loaded', [createUnloadedSession('s1'), createLoadedSession('s2')]],
  ])('writes no standard structure and warns when the start session is %s', async (_case, laterSessions) => {
    const user = userEvent.setup()
    const manager = createSwitchableSessionManager([createLoadedSession('s1'), createLoadedSession('s2')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await selectThingTree(user)
    manager.sessions = laterSessions
    manager.activeSessionId = 's2'
    publishedStructure.document = STATION_DOCUMENT
    rerenderLayout()

    expect(manager.updateSessionDiagram).not.toHaveBeenCalled()
    expect(manager.markSessionDirty).not.toHaveBeenCalled()
    expect(toast.warning).toHaveBeenCalledWith('targetGone')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('writes a file into the session the file dialog was opened in', async () => {
    const user = userEvent.setup()
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })
    const manager = createSwitchableSessionManager([createLoadedSession('s1'), createLoadedSession('s2')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    manager.activeSessionId = 's2'
    rerenderLayout()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'model.json', { type: 'application/json' })] },
    })

    await waitFor(() => {
      expect(manager.setSession).toHaveBeenCalledWith('s1', expect.objectContaining({ diagram: imported }))
    })
    expect(manager.setSession).not.toHaveBeenCalledWith('s2', expect.anything())
  })

  it('writes no file that arrives after the editor became read-only', async () => {
    const user = userEvent.setup()
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    const { promise, resolve } = Promise.withResolvers<diagramFileService.DiagramImportFile>()
    vi.spyOn(diagramFileService, 'readImportFile').mockReturnValueOnce(promise)
    const manager = createSwitchableSessionManager([createLoadedSession('s1')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'model.json', { type: 'application/json' })] },
    })
    rerenderLayout(true)
    await act(async () => resolve({ diagram: imported, document: {} }))

    expect(manager.setSession).not.toHaveBeenCalled()
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('writes no file and warns when the start session is removed while the file is read', async () => {
    const user = userEvent.setup()
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    const { promise, resolve } = Promise.withResolvers<diagramFileService.DiagramImportFile>()
    vi.spyOn(diagramFileService, 'readImportFile').mockReturnValueOnce(promise)
    const manager = createSwitchableSessionManager([createLoadedSession('s1'), createLoadedSession('s2')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'model.json', { type: 'application/json' })] },
    })
    manager.sessions = [createLoadedSession('s2')]
    manager.activeSessionId = 's2'
    rerenderLayout()
    resolve({ diagram: imported, document: {} })

    await waitFor(() => {
      expect(toast.warning).toHaveBeenCalledWith('targetGone')
    })
    expect(manager.setSession).not.toHaveBeenCalled()
    expect(toast.success).not.toHaveBeenCalled()
  })

  it.each([['addButton'], ['confirmButton']])(
    'writes no file and warns when the start session is removed while the import question is open (%s)',
    async buttonTestId => {
      const user = userEvent.setup()
      const document = {
        $ref: '#/$defs/Station',
        $defs: { Station: { type: 'object', title: 'Station', properties: { name: { type: 'string' } } } },
      }
      const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
      vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document })
      const startSession = {
        ...createLoadedSession('s1'),
        diagram: createMockDiagram([createSampleNode('node-existing', 'ExistingClass')], 'Model s1'),
      }
      const manager = createSwitchableSessionManager([startSession, createLoadedSession('s2')], 's1')
      const { rerenderLayout } = renderWithManager(manager)

      await user.click(screen.getByRole('button', { name: 'import.title' }))
      await user.click(await screen.findByText('import.fromFile'))
      fireEvent.change(screen.getByTestId('diagram-file-input'), {
        target: { files: [new File(['{}'], 'model.json', { type: 'application/json' })] },
      })
      await waitFor(() => {
        expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
      })
      manager.sessions = [createLoadedSession('s2')]
      manager.activeSessionId = 's2'
      rerenderLayout()
      fireEvent.click(screen.getByTestId(buttonTestId))

      expect(manager.setSession).not.toHaveBeenCalled()
      expect(toast.warning).toHaveBeenCalledWith('targetGone')
      expect(toast.success).not.toHaveBeenCalled()
    },
  )

  it('writes no standard structure and shows no warning when it arrives after the editor became read-only', async () => {
    const user = userEvent.setup()
    const manager = createSwitchableSessionManager([createLoadedSession('s1')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await selectThingTree(user)
    publishedStructure.document = STATION_DOCUMENT
    rerenderLayout(true)

    expect(manager.updateSessionDiagram).not.toHaveBeenCalled()
    expect(manager.markSessionDirty).not.toHaveBeenCalled()
    expect(toast.warning).not.toHaveBeenCalled()
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('adds no file when the import question is answered after the editor became read-only', async () => {
    const user = userEvent.setup()
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({
      diagram: imported,
      document: STATION_DOCUMENT,
    })
    const startSession = {
      ...createLoadedSession('s1'),
      diagram: createMockDiagram([createSampleNode('node-existing', 'ExistingClass')], 'Model s1'),
    }
    const manager = createSwitchableSessionManager([startSession], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'model.json', { type: 'application/json' })] },
    })
    await waitFor(() => {
      expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
    })
    rerenderLayout(true)
    fireEvent.click(screen.getByTestId('addButton'))

    expect(manager.setSession).not.toHaveBeenCalled()
    expect(manager.updateSessionDiagram).not.toHaveBeenCalled()
    expect(toast.success).not.toHaveBeenCalled()
  })
})
