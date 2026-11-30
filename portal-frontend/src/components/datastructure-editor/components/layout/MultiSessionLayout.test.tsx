import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ReactNode } from 'react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { DatastructureStatusType } from '@/types/datastructures'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import * as diagramFileService from '../../services/diagramFileService'
import { DiagramImportError } from '../../services/diagramFileService'
import { diagramReducer } from '../../services/diagramService'
import * as jsonSchemaExportService from '../../services/jsonSchemaExportService'
import { SchemaExportError } from '../../services/jsonSchemaExportService'
import type { DatastructureDiagram, DatastructureNode, DiagramAction } from '../../types/diagram'
import type { ActiveSessionState, DiagramSession, RemoveTabAction, UseMultiSessionReturn } from '../../types/session'
import type { VersionInfoSectionProps } from '../info-panel/VersionInfoSection'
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

vi.mock('../inspector/PropertyInspector', () => ({
  PropertyInspector: () => <div data-testid="property-inspector" />,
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

// Like the session manager: the action is applied to the current diagram of the session.
const applyToSession = (
  manager: { sessions: DiagramSession[]; updateSessionDiagram: (id: string, diagram: DatastructureDiagram) => void },
  sessionId: string,
  action: DiagramAction,
) => {
  const session = manager.sessions.find(candidate => candidate.id === sessionId)
  if (session?.isLoaded) manager.updateSessionDiagram(sessionId, diagramReducer(session.diagram, action))
}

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
  isActiveSessionReadOnly?: boolean
  onStartEmptyVersion?: () => void
  versionInfoSectionProps?: VersionInfoSectionProps
  savedStatus?: DatastructureStatusType
  activeSessionState?: ActiveSessionState
  onRetry?: () => void
  hasBottomBar?: boolean
  toolbarActions?: ReactNode
  infoPanelCustomElement?: ReactNode
}

const renderLayout = (options: RenderLayoutOptions = {}) => {
  const {
    diagram = createMockDiagram(),
    isReadOnly = false,
    canExportDiagram,
    hasDatastructureId = true,
    isActiveSessionReadOnly,
    onStartEmptyVersion,
    versionInfoSectionProps,
    savedStatus,
    activeSessionState,
    onRetry,
    hasBottomBar,
    toolbarActions,
    infoPanelCustomElement,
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
    applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(mockSessionManager, id, action)),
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
          isActiveSessionReadOnly={isActiveSessionReadOnly}
          onStartEmptyVersion={onStartEmptyVersion}
          versionInfoSectionProps={versionInfoSectionProps}
          savedStatus={savedStatus}
          activeSessionState={activeSessionState}
          onRetry={onRetry}
          hasBottomBar={hasBottomBar}
          toolbarActions={toolbarActions}
          infoPanelCustomElement={infoPanelCustomElement}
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
  await user.click(screen.getByRole('button', { name: 'import' }))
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

    await user.click(screen.getByRole('button', { name: 'import' }))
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

  it('runs an imported edge without side handles from the right of its target to the left of its source', async () => {
    const imported = {
      ...createMockDiagram([createSampleNode('node-1', 'Whole'), createSampleNode('node-2', 'Part')], 'ImportedModel'),
      edges: [
        {
          id: 'edge-1',
          type: 'composition',
          source: 'node-2',
          target: 'node-1',
          data: { relationship: { id: 'rel-1', type: 'composition', source: 'node-2', target: 'node-1' } },
        },
      ],
    } as DatastructureDiagram
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })
    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'Untitled Diagram') })

    await openFileDialog()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'valid.json', { type: 'application/json' })] },
    })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({
          diagram: expect.objectContaining({
            edges: [expect.objectContaining({ sourceHandle: 'left', targetHandle: 'right' })],
          }),
        }),
      )
    })
  })

  it('draws a node without the inline border that older versions saved with it', () => {
    const node = { ...createSampleNode('n1', 'Sensor'), style: { border: '2px solid #333', minHeight: 80 } }
    const { container } = renderLayout({ diagram: createMockDiagram([node]) })

    const wrapper = container.querySelector('.react-flow__node')
    expect(wrapper).not.toBeNull()
    expect(wrapper?.getAttribute('style')).not.toContain('#333')
    expect(wrapper?.getAttribute('style')).not.toContain('min-height')
  })

  it('adds a new class without an inline style on the node', () => {
    const { mockSessionManager } = renderLayout()

    fireEvent.click(screen.getByRole('button', { name: 'addClass' }))

    const added = vi.mocked(mockSessionManager.updateSessionDiagram).mock.calls[0][1] as DatastructureDiagram
    expect(added.nodes[0].style).toBeUndefined()
  })

  it('opens every version with all nodes expanded', () => {
    const sessions = [
      { ...createMockSession(createMockDiagram([createSampleNode('n1', 'Sensor')])), id: 's1', name: 'Version 1.0.0' },
      { ...createMockSession(createMockDiagram([createSampleNode('n1', 'Station')])), id: 's2', name: 'Version 2.0.0' },
    ]
    const manager = {
      sessions,
      activeSessionId: 's1',
      getActiveSession: () => sessions.find(session => session.id === manager.activeSessionId) ?? null,
      getLoadedActiveSession: () => sessions.find(session => session.id === manager.activeSessionId) ?? null,
      switchToSession: vi.fn((id: string) => {
        manager.activeSessionId = id
      }),
      updateSessionDiagram: vi.fn(),
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(manager, id, action)),
      markSessionDirty: vi.fn(),
      markFieldClean: vi.fn(),
    }
    const renderElement = () => (
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={false}>
          <MultiSessionLayout
            externalSessionManager={{ ...manager } as unknown as UseMultiSessionReturn}
            isMultiSessionMode={true}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>
    )
    const { rerender } = render(renderElement())

    fireEvent.click(screen.getByRole('button', { name: 'collapse' }))
    expect(screen.getByRole('button', { name: 'collapse' })).toHaveAttribute('aria-pressed', 'true')

    fireEvent.click(screen.getByText('Version 2.0.0'))
    rerender(renderElement())

    expect(screen.getByRole('button', { name: 'collapse' })).toHaveAttribute('aria-pressed', 'false')
  })

  it('imports directly without modal when the canvas has no existing nodes', async () => {
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })

    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'Untitled Diagram') })
    const tabLabel = mockSessionManager.sessions[0].name

    const fileInput = screen.getByTestId('diagram-file-input')
    const file = new File(['{}'], 'valid.json', { type: 'application/json' })

    await openFileDialog()
    fireEvent.change(fileInput, { target: { files: [file] } })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({
          diagram: expect.objectContaining({ name: 'ImportedModel', nodes: imported.nodes }),
          name: tabLabel,
          isDirty: true,
          dirtyFields: new Set(['model', 'modelName']),
        }),
      )
      expect(toast.success).toHaveBeenCalledWith('import.success')
    })
    expect(screen.queryByText('import.overwriteModal.title')).not.toBeInTheDocument()
  })

  it('takes the model name of the file over a custom one and keeps the tab label', async () => {
    const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], 'ImportedModel')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })
    const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'MyCustomStructure') })
    const tabLabel = mockSessionManager.sessions[0].name

    await openFileDialog()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'valid.json', { type: 'application/json' })] },
    })

    await waitFor(() => {
      expect(mockSessionManager.setSession).toHaveBeenCalledWith(
        'session-1',
        expect.objectContaining({
          diagram: expect.objectContaining({ name: 'ImportedModel' }),
          name: tabLabel,
          dirtyFields: new Set(['model', 'modelName']),
        }),
      )
    })
  })

  it.each(['', 'Untitled Diagram'])(
    'keeps the current model name when the file has none (%j) and does not mark it unsaved',
    async fileModelName => {
      const imported = createMockDiagram([createSampleNode('node-1', 'ImportedClass')], fileModelName)
      vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document: {} })
      const { mockSessionManager } = renderLayout({ diagram: createMockDiagram([], 'MyCustomStructure') })

      await openFileDialog()
      fireEvent.change(screen.getByTestId('diagram-file-input'), {
        target: { files: [new File(['{}'], 'valid.json', { type: 'application/json' })] },
      })

      await waitFor(() => {
        expect(mockSessionManager.setSession).toHaveBeenCalledWith(
          'session-1',
          expect.objectContaining({
            diagram: expect.objectContaining({ name: 'MyCustomStructure' }),
            dirtyFields: new Set(['model']),
          }),
        )
      })
    },
  )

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
        diagram: expect.objectContaining({ name: 'ImportedModel', nodes: imported.nodes }),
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
        expect.objectContaining({ dirtyFields: new Set(['description', 'status', 'model', 'modelName']) }),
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
    const imported = createMockDiagram([], 'Stations')
    vi.spyOn(diagramFileService, 'readImportFile').mockResolvedValueOnce({ diagram: imported, document })

    const { mockSessionManager } = renderLayout({
      diagram: { ...createMockDiagram([existingNode], 'Untitled Diagram'), importedStructures: pins },
    })

    await openFileDialog()
    fireEvent.change(screen.getByTestId('diagram-file-input'), {
      target: { files: [new File(['{}'], 'stations.json', { type: 'application/json' })] },
    })
    await waitFor(() => {
      expect(screen.getByText('import.overwriteModal.title')).toBeInTheDocument()
    })

    fireEvent.click(screen.getByTestId('addButton'))

    const [sessionId, updated] = mockSessionManager.updateSessionDiagram.mock.calls[0]
    expect(sessionId).toBe('session-1')
    expect(updated.nodes.map((node: DatastructureNode) => node.data.element.name)).toEqual(['ExistingClass', 'Station'])
    expect(updated.importedStructures).toEqual(pins)
    expect(mockSessionManager.markSessionDirty).toHaveBeenCalledWith('session-1', 'model')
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
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(sessionManager, id, action)),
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
    const buildExportSpy = vi.spyOn(jsonSchemaExportService, 'exportToJsonSchema').mockReturnValueOnce({ test: true })
    const downloadSpy = vi.spyOn(diagramFileService, 'downloadDiagramFile').mockImplementation(() => {})
    renderTabs({ getVersionName: id => (id === 'v2' ? '2.0.0' : null) })

    await exportTab(1)

    expect(buildExportSpy).toHaveBeenCalledWith(expect.objectContaining({ name: 'Model draft' }))
    expect(downloadSpy).toHaveBeenCalledWith({ test: true }, 'School-draft.json')
    expect(toast.success).toHaveBeenCalledWith('export.success')
  })

  it('uses the version name of the editor without a version name per tab', async () => {
    vi.spyOn(jsonSchemaExportService, 'exportToJsonSchema').mockReturnValueOnce({ test: true })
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
    vi.spyOn(jsonSchemaExportService, 'exportToJsonSchema').mockImplementationOnce(() => {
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

  it('shows the extra info panel content even without version information', () => {
    renderLayout({ infoPanelCustomElement: <p>Extra content</p> })

    expect(screen.getByText('Extra content')).toBeInTheDocument()
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()
  })

  it('shows the given actions in the toolbar', () => {
    renderLayout({ toolbarActions: <button type="button">My action</button> })
    expect(within(screen.getByTestId('toolbar')).getByRole('button', { name: 'My action' })).toBeInTheDocument()
  })
})

describe('MultiSessionLayout canvas and property inspector', () => {
  it('renders canvas and property inspector for a loaded active session', () => {
    renderLayout()

    expect(screen.getByTestId('datastructureCanvas')).toBeInTheDocument()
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
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(sessionManager, id, action)),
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
    expect(screen.queryByTestId('datastructureCanvas')).not.toBeInTheDocument()
    expect(screen.queryByTestId('property-inspector')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'import' })).not.toBeInTheDocument()
  })

  it('keeps "New version" enabled when only the active session is read-only', () => {
    renderLayout({ isActiveSessionReadOnly: true, onStartEmptyVersion: vi.fn() })

    expect(screen.getByTestId('newVersionButton')).toBeEnabled()
  })

  it.each([
    ['the page', { isReadOnly: true }],
    ['the active session', { isActiveSessionReadOnly: true }],
  ])('keeps the property panel, the bottom bar and the import visible when %s is read-only', (_, readOnlyOptions) => {
    renderLayout(readOnlyOptions)

    expect(screen.getByTestId('property-inspector')).toBeInTheDocument()
    expect(screen.getByTestId('bottomBar')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import' })).toBeDisabled()
  })

  it('disables "New version" when the page is read-only', () => {
    renderLayout({ isReadOnly: true, onStartEmptyVersion: vi.fn() })

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
  })

  it.each([
    ['addClass', 'class'],
    ['addEnumeration', 'enumeration'],
  ])('adds an element from the bottom bar with %s', async (button, elementType) => {
    const { mockSessionManager } = renderLayout()

    await userEvent.click(screen.getByRole('button', { name: button }))

    const [sessionId, diagram] = vi.mocked(mockSessionManager.updateSessionDiagram).mock.calls.at(-1)!
    expect(sessionId).toBe('session-1')
    expect(diagram.nodes.map((node: DatastructureNode) => node.data.element.type)).toEqual([elementType])
  })

  it('shows no bottom bar when asked not to', () => {
    renderLayout({ hasBottomBar: false })

    expect(screen.getByTestId('datastructureCanvas')).toBeInTheDocument()
    expect(screen.queryByTestId('bottomBar')).not.toBeInTheDocument()
  })

  it.each([
    ['loading', 'loading'],
    ['noVersions', 'title'],
  ] as const)('shows the %s state instead of canvas and property panel', (activeSessionState, text) => {
    renderLayout({ activeSessionState })

    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.queryByTestId('datastructureCanvas')).not.toBeInTheDocument()
    expect(screen.queryByTestId('property-inspector')).not.toBeInTheDocument()
  })

  it('starts an empty version from the "New version" menu of the state without versions', async () => {
    const onStartEmptyVersion = vi.fn()
    renderLayout({ activeSessionState: 'noVersions', onStartEmptyVersion })

    expect(screen.getByText('description')).toBeInTheDocument()
    expect(screen.getAllByTestId('newVersionButton')).toHaveLength(1)
    expect(screen.queryByText('TestDiagram')).not.toBeInTheDocument()
    await userEvent.click(screen.getByTestId('newVersionButton'))
    await userEvent.click(await screen.findByText('startEmpty'))
    expect(onStartEmptyVersion).toHaveBeenCalledTimes(1)
  })

  it.each([
    ['no version may be created', {}],
    ['the editor is read-only', { onStartEmptyVersion: vi.fn(), isReadOnly: true }],
  ])('only informs without versions when %s', (_case, options) => {
    renderLayout({ activeSessionState: 'noVersions', ...options })

    expect(screen.getByText('readOnlyDescription')).toBeInTheDocument()
    expect(screen.queryByText('description')).not.toBeInTheDocument()
    expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
  })

  it('shows the error state with a retry', () => {
    const onRetry = vi.fn()
    renderLayout({ activeSessionState: 'error', onRetry })

    expect(screen.getByText('errors.loadingError')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'activeSession.retry' }))
    expect(onRetry).toHaveBeenCalledTimes(1)
  })
})

describe('MultiSessionLayout built-from structures', () => {
  it('shows no built-from structures and no empty toolbar for a diagram built from a structure', () => {
    const builtFrom = {
      ...createMockDiagram([], 'Stations'),
      importedStructures: [
        {
          urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
          name: 'ThingTree',
        },
      ],
    }

    renderLayout({ diagram: builtFrom })

    expect(screen.queryByText('ThingTree', { exact: false })).not.toBeInTheDocument()
    expect(screen.queryByText('loadStandard.pinned')).not.toBeInTheDocument()
    expect(screen.queryByTestId('toolbar')).not.toBeInTheDocument()
  })
})

describe('MultiSessionLayout version information', () => {
  const versionInfoSectionPropsOf = (overrides: Partial<VersionInfoSectionProps> = {}): VersionInfoSectionProps => ({
    version: '1.0.0',
    description: 'First',
    status: 'DRAFT',
    isInUse: false,
    isInUseByReleased: false,
    ...overrides,
  })

  it('shows the version information on the left only when it is given', () => {
    const { unmount } = renderLayout({ versionInfoSectionProps: versionInfoSectionPropsOf() })
    expect(screen.getByTestId('versionInfoSection')).toBeInTheDocument()
    unmount()

    renderLayout()
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()
  })

  it('shows the tab bar across the whole width above the panels and the canvas', () => {
    renderLayout({ versionInfoSectionProps: versionInfoSectionPropsOf(), onStartEmptyVersion: vi.fn() })
    const newVersionButton = screen.getByTestId('newVersionButton')
    const versionInfo = screen.getByTestId('versionInfoSection')

    let commonAncestor = versionInfo.parentElement!
    while (!commonAncestor.contains(newVersionButton)) commonAncestor = commonAncestor.parentElement!
    const row = [...commonAncestor.children].find(child => child.contains(versionInfo))!

    expect(row).toContainElement(screen.getByTestId('datastructureCanvas'))
    expect(row).toContainElement(screen.getByTestId('property-inspector'))
    expect(row).not.toContainElement(newVersionButton)
  })

  it('shows the elements of the loaded version below the version information', () => {
    renderLayout({ versionInfoSectionProps: versionInfoSectionPropsOf() })

    expect(screen.getByTestId('elementsAndReferencesSection')).toBeInTheDocument()
  })

  it('shows no elements while the content of the active version is not loaded', () => {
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
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(sessionManager, id, action)),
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
            versionInfoSectionProps={versionInfoSectionPropsOf()}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>,
    )

    expect(screen.getByTestId('versionInfoSection')).toBeInTheDocument()
    expect(screen.queryByTestId('elementsAndReferencesSection')).not.toBeInTheDocument()
  })

  it('collapses and expands the panel and keeps it collapsed after a tab switch', () => {
    const sessions = [
      { ...createMockSession(createMockDiagram([], 'Model 1')), id: 's1', name: 'Version 1.0.0' },
      { ...createMockSession(createMockDiagram([], 'Model 2')), id: 's2', name: 'Version 2.0.0' },
    ]
    const manager = {
      sessions,
      activeSessionId: 's1',
      getActiveSession: () => sessions.find(session => session.id === manager.activeSessionId) ?? null,
      getLoadedActiveSession: () => sessions.find(session => session.id === manager.activeSessionId) ?? null,
      switchToSession: vi.fn((id: string) => {
        manager.activeSessionId = id
      }),
      updateSessionDiagram: vi.fn(),
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(manager, id, action)),
      markSessionDirty: vi.fn(),
      markFieldClean: vi.fn(),
    }
    const renderElement = () => (
      <QueryClientProvider client={queryClient}>
        <ReadOnlyProvider isReadOnly={false}>
          <MultiSessionLayout
            externalSessionManager={{ ...manager } as unknown as UseMultiSessionReturn}
            isMultiSessionMode={true}
            versionInfoSectionProps={versionInfoSectionPropsOf({
              version: manager.activeSessionId === 's1' ? '1.0.0' : '2.0.0',
            })}
          />
        </ReadOnlyProvider>
      </QueryClientProvider>
    )
    const { rerender } = render(renderElement())

    fireEvent.click(screen.getByRole('button', { name: 'collapseInfo' }))
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()

    fireEvent.click(screen.getByText('Version 2.0.0'))
    expect(manager.switchToSession).toHaveBeenCalledWith('s2')
    rerender(renderElement())
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'expandInfo' }))
    expect(within(screen.getByTestId('versionInfoSection')).getByText('2.0.0')).toBeInTheDocument()
  })

  it.each([
    [true, 'readOnlyNotice.inUse'],
    [false, 'readOnlyNotice.available'],
  ])('shows a read-only notice for a saved available version (in use: %s)', (inUse, notice) => {
    renderLayout({
      versionInfoSectionProps: versionInfoSectionPropsOf({ status: 'AVAILABLE', isInUse: inUse }),
      savedStatus: 'AVAILABLE',
    })

    expect(screen.getByText(notice)).toBeInTheDocument()
  })

  it('shows no read-only notice for a draft', () => {
    renderLayout({ versionInfoSectionProps: versionInfoSectionPropsOf({ status: 'AVAILABLE' }), savedStatus: 'DRAFT' })

    expect(screen.queryByText(/readOnlyNotice/)).not.toBeInTheDocument()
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
      applyDiagramAction: vi.fn((id: string, action: DiagramAction) => applyToSession(manager, id, action)),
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

  beforeEach(() => {
    vi.clearAllMocks()
    publishedStructure.document = undefined
  })

  const selectThingTree = async (user: ReturnType<typeof userEvent.setup>) => {
    await user.click(screen.getByRole('button', { name: 'import' }))
    await user.click(await screen.findByText('import.standard'))
    ;(await screen.findByText('FROST')).focus()
    await user.keyboard('{ArrowRight}')
    ;(await screen.findByText('ThingTree')).focus()
    await user.keyboard('{Enter}')
  }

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

    await user.click(screen.getByRole('button', { name: 'import' }))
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

    await user.click(screen.getByRole('button', { name: 'import' }))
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

    await user.click(screen.getByRole('button', { name: 'import' }))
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

      await user.click(screen.getByRole('button', { name: 'import' }))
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

  it('writes no standard structure and warns when it arrives after the editor became read-only', async () => {
    const user = userEvent.setup()
    const manager = createSwitchableSessionManager([createLoadedSession('s1')], 's1')
    const { rerenderLayout } = renderWithManager(manager)

    await selectThingTree(user)
    publishedStructure.document = STATION_DOCUMENT
    rerenderLayout(true)

    expect(manager.updateSessionDiagram).not.toHaveBeenCalled()
    expect(manager.markSessionDirty).not.toHaveBeenCalled()
    expect(toast.warning).toHaveBeenCalledWith('targetReadOnly')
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

    await user.click(screen.getByRole('button', { name: 'import' }))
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
