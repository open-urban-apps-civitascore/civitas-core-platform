import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import type { DiagramSession, LoadedDiagramSession } from '../../types/session'
import { TabBar } from './TabBar'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@xyflow/react', () => ({
  useReactFlow: () => ({ fitView: vi.fn() }),
}))

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({
    diagram: { id: 'd1', name: 'D', nodes: [], edges: [], lastModified: new Date(), isDirty: false },
    dispatch: vi.fn(),
  }),
}))

vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructures: () => ({ isLoading: false, data: { data: [] } }),
  useGetPublishedStructure: () => ({ data: undefined, isPlaceholderData: false, isError: false }),
}))

const createMockSession = (overrides?: Partial<LoadedDiagramSession>): LoadedDiagramSession => ({
  id: 'session-1',
  name: 'Untitled Diagram',
  isLoaded: true,
  diagram: {
    id: 'diagram-1',
    name: 'Untitled Diagram',
    nodes: [],
    edges: [],
    lastModified: new Date(),
    isDirty: false,
  },
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(),
  created: new Date(),
  ...overrides,
})

const renderTabBar = (props?: Partial<React.ComponentProps<typeof TabBar>>, isReadOnly = false) => {
  const defaultProps: React.ComponentProps<typeof TabBar> = {
    sessions: [createMockSession()],
    activeSessionId: 'session-1',
    isMultiSessionMode: true,
    isActiveSessionLoaded: true,
    isNewVersionDisabled: false,
    isRemoveDisabled: false,
    onSelectSession: vi.fn(),
    onImportClick: vi.fn(),
    getSessionDiagram: vi.fn(() => null),
    mergeStructureIntoSession: vi.fn(() => false),
    ...props,
  }

  return {
    ...render(
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <TabBar {...defaultProps} />
      </ReadOnlyProvider>,
    ),
    props: defaultProps,
  }
}

describe('TabBar', () => {
  it('displays the session name as the tab label', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })] })

    expect(screen.getByText('Version 1.0.0')).toBeInTheDocument()
  })

  it('displays dirty indicator bullet when session is dirty', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'SchoolModel', isDirty: true })] })

    expect(screen.getByText('•')).toBeInTheDocument()
  })

  it('calls onSelectSession when clicking a tab', () => {
    const { props } = renderTabBar()

    fireEvent.click(screen.getByText('Untitled Diagram'))
    expect(props.onSelectSession).toHaveBeenCalledWith('session-1')
  })

  it('shows no input field on double-click, a tab cannot be renamed', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'SchoolModel' })] })

    fireEvent.doubleClick(screen.getByText('SchoolModel'))

    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.getByText('SchoolModel')).toBeInTheDocument()
  })

  it('renders the Import button', () => {
    renderTabBar()

    expect(screen.getByRole('button', { name: 'import.title' })).toBeInTheDocument()
  })

  it('calls onImportClick when choosing the file in the Import menu', async () => {
    const user = userEvent.setup()
    const { props } = renderTabBar()

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    expect(props.onImportClick).toHaveBeenCalledTimes(1)
  })

  it('enables Import when the active session is loaded and disables it when it is not', () => {
    const { unmount } = renderTabBar()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeEnabled()
    unmount()

    renderTabBar({ isActiveSessionLoaded: false })
    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('shows the Import button disabled in read-only mode', () => {
    renderTabBar({}, true)

    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('does not render session tabs when isMultiSessionMode is false', () => {
    renderTabBar({ isMultiSessionMode: false, sessions: [createMockSession({ name: 'SchoolModel' })] })

    expect(screen.queryByText('SchoolModel')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeInTheDocument()
  })

  it('exports an inactive tab from its menu without switching to it', async () => {
    const user = userEvent.setup()
    const onExportSession = vi.fn()
    const { props } = renderTabBar({
      sessions: [
        createMockSession({ id: 'session-1', name: 'Version 1.0.0' }),
        createMockSession({ id: 'session-2', name: 'Version 2.0.0' }),
      ],
      onExportSession,
    })

    await user.click(screen.getAllByRole('button', { name: 'tabActions' })[1])
    await user.click(await screen.findByText('export.menuTitle'))

    expect(onExportSession).toHaveBeenCalledWith('session-2')
    expect(props.onSelectSession).not.toHaveBeenCalled()
  })

  it('shows the export entry with its subtitle and disables it for an unloaded session', async () => {
    const user = userEvent.setup()
    const unloaded: DiagramSession = {
      id: 'session-1',
      name: 'Version 1.0.0',
      isLoaded: false,
      isDirty: false,
      dirtyFields: new Set(),
      lastModified: new Date(),
      created: new Date(),
    }
    renderTabBar({ sessions: [unloaded], onExportSession: vi.fn() })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findByText('export.menuSubtitle')).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: /export.menuTitle/ })).toHaveAttribute('aria-disabled', 'true')
  })

  it('shows a red delete below a separator under the export entry', async () => {
    const user = userEvent.setup()
    const onSelect = vi.fn()
    const { props } = renderTabBar({ onExportSession: vi.fn(), getRemoveAction: () => ({ kind: 'delete', onSelect }) })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    const items = await screen.findAllByRole('menuitem')
    expect(items.map(item => item.textContent)).toEqual([
      'export.menuTitleexport.menuSubtitle',
      'tabMenu.deleteTitletabMenu.deleteSubtitle',
    ])
    expect(screen.getByRole('separator')).toBeInTheDocument()
    expect(items[1]).toHaveAttribute('data-variant', 'destructive')
    expect(items[1].querySelector('.lucide-trash-2')).toBeInTheDocument()
    await user.click(items[1])
    expect(onSelect).toHaveBeenCalledTimes(1)
    expect(props.onSelectSession).not.toHaveBeenCalled()
  })

  it('shows discard instead of delete for a tab that asks for it', async () => {
    const user = userEvent.setup()
    renderTabBar({ getRemoveAction: () => ({ kind: 'discard', onSelect: vi.fn() }) })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findByRole('menuitem', { name: /tabMenu.discardTitle/ })).toHaveAttribute(
      'data-variant',
      'default',
    )
    expect(screen.getByText('tabMenu.discardSubtitle')).toBeInTheDocument()
    expect(screen.queryByText('tabMenu.deleteTitle')).not.toBeInTheDocument()
  })

  it('offers no remove entry for a tab without one', async () => {
    const user = userEvent.setup()
    renderTabBar({ onExportSession: vi.fn(), getRemoveAction: () => null })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findAllByRole('menuitem')).toHaveLength(1)
    expect(screen.queryByRole('separator')).not.toBeInTheDocument()
  })

  it('disables the remove entry when asked to', async () => {
    const user = userEvent.setup()
    renderTabBar({ getRemoveAction: () => ({ kind: 'delete', onSelect: vi.fn() }), isRemoveDisabled: true })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findByRole('menuitem')).toHaveAttribute('aria-disabled', 'true')
  })

  it('offers no tab menu without export and remove', () => {
    renderTabBar()

    expect(screen.queryByRole('button', { name: 'tabActions' })).not.toBeInTheDocument()
  })

  it('shows "New version" before the first tab when it can start an empty version', async () => {
    const onStartEmptyVersion = vi.fn()
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })], onStartEmptyVersion })

    const newVersionButton = screen.getByTestId('newVersionButton')
    expect(
      newVersionButton.compareDocumentPosition(screen.getByText('Version 1.0.0')) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy()
    await userEvent.click(newVersionButton)
    await userEvent.click(await screen.findByText('startEmpty'))
    expect(onStartEmptyVersion).toHaveBeenCalledTimes(1)
  })

  it('shows no "New version" without the callback', () => {
    renderTabBar()

    expect(screen.queryByTestId('newVersionButton')).not.toBeInTheDocument()
  })

  it('disables "New version" when asked to', () => {
    renderTabBar({ onStartEmptyVersion: vi.fn(), isNewVersionDisabled: true })

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
  })

  it('offers no button to add, close or export a tab in the bar', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })] })

    expect(screen.getAllByRole('button').map(button => button.getAttribute('title'))).toEqual(['import.title'])
  })
})
