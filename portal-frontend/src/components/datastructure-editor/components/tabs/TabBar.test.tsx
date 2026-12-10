import { fireEvent, render, screen, within } from '@testing-library/react'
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
    isNewVersionDisabled: false,
    isRemoveDisabled: false,
    onSelectSession: vi.fn(),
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

  it('shows the tabLabel instead of the name when it is set and keeps the name as the accessible label', () => {
    renderTabBar({
      sessions: [createMockSession({ name: 'Version 1.0.0', tabLabel: <span>Rich label</span> })],
    })

    expect(screen.getByText('Rich label')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Version 1.0.0' })).toBeInTheDocument()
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

  it('does not render session tabs when isMultiSessionMode is false', () => {
    renderTabBar({ isMultiSessionMode: false, sessions: [createMockSession({ name: 'SchoolModel' })] })

    expect(screen.queryByText('SchoolModel')).not.toBeInTheDocument()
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

  it('shows duplicate at the top of the tab menu and duplicates the tab', async () => {
    const user = userEvent.setup()
    const duplicate = vi.fn()
    const getDuplicateAction = vi.fn(() => duplicate)
    renderTabBar({
      getDuplicateAction,
      onExportSession: vi.fn(),
      getRemoveAction: () => ({ kind: 'delete', onSelect: vi.fn() }),
    })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    const items = await screen.findAllByRole('menuitem')
    expect(items.map(item => item.textContent)).toEqual([
      'tabMenu.duplicateTitletabMenu.duplicateSubtitle',
      'export.menuTitleexport.menuSubtitle',
      'tabMenu.deleteTitletabMenu.deleteSubtitle',
    ])
    expect(getDuplicateAction).toHaveBeenCalledWith('session-1')
    await user.click(items[0])
    expect(duplicate).toHaveBeenCalledTimes(1)
  })

  it('shows the tab menu with only duplicate and a separator above delete', async () => {
    const user = userEvent.setup()
    renderTabBar({
      getDuplicateAction: () => vi.fn(),
      getRemoveAction: () => ({ kind: 'delete', onSelect: vi.fn() }),
    })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findAllByRole('menuitem')).toHaveLength(2)
    expect(screen.getByRole('separator')).toBeInTheDocument()
  })

  it('disables the duplicate entry together with the remove entry', async () => {
    const user = userEvent.setup()
    renderTabBar({ getDuplicateAction: () => vi.fn(), isRemoveDisabled: true })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findByRole('menuitem', { name: /tabMenu.duplicateTitle/ })).toHaveAttribute(
      'aria-disabled',
      'true',
    )
  })

  it('offers no duplicate entry for a tab without one', async () => {
    const user = userEvent.setup()
    renderTabBar({ getDuplicateAction: () => null, onExportSession: vi.fn() })

    await user.click(screen.getByRole('button', { name: 'tabActions' }))

    expect(await screen.findAllByRole('menuitem')).toHaveLength(1)
    expect(screen.queryByText('tabMenu.duplicateTitle')).not.toBeInTheDocument()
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

  it('shows "New version" with only the callback to duplicate', async () => {
    const onDuplicate = vi.fn()
    renderTabBar({ onDuplicate })

    await userEvent.click(screen.getByTestId('newVersionButton'))
    await userEvent.click(await screen.findByText('duplicate'))

    expect(onDuplicate).toHaveBeenCalledTimes(1)
    expect(screen.queryByText('startEmpty')).not.toBeInTheDocument()
  })

  it('disables "New version" when asked to', () => {
    renderTabBar({ onStartEmptyVersion: vi.fn(), isNewVersionDisabled: true })

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
  })

  it('offers no button to add, close, export or import in the bar', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })] })

    const tabGroup = screen.getByRole('group', { name: 'versionTabs' })
    const barButtons = screen.getAllByRole('button').flatMap(button => (tabGroup.contains(button) ? [] : [button]))
    expect(barButtons).toEqual([])
  })

  it('groups the tabs under a name and marks the active one as current with a blue line', () => {
    renderTabBar({
      sessions: [
        createMockSession({ id: 'session-1', name: 'Version 2.0.0' }),
        createMockSession({ id: 'session-2', name: 'Version 1.0.0' }),
      ],
    })

    const group = screen.getByRole('group', { name: 'versionTabs' })
    const activeTab = within(group).getByRole('button', { name: 'Version 2.0.0' })
    const otherTab = within(group).getByRole('button', { name: 'Version 1.0.0' })
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument()
    expect(activeTab).toHaveAttribute('aria-current', 'true')
    expect(otherTab).not.toHaveAttribute('aria-current')
    expect(activeTab.parentElement).toHaveClass('border-b-primary')
    expect(otherTab.parentElement).toHaveClass('border-transparent')
  })

  it('names an unsaved tab without reading out the dot', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0', isDirty: true })] })

    expect(screen.getByRole('button', { name: 'Version 1.0.0 unsavedTab' })).toBeInTheDocument()
    expect(screen.getByText('•')).toHaveAttribute('aria-hidden', 'true')
  })

  it('places the tab menu next to the tab, not inside it', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })], onExportSession: vi.fn() })

    const tab = screen.getByRole('button', { name: 'Version 1.0.0' })
    const menuButton = screen.getByRole('button', { name: 'tabActions' })
    expect(tab).not.toContainElement(menuButton)
    expect(tab.parentElement).toContainElement(menuButton)
  })

  describe('when the tabs do not fit', () => {
    const fakeScrolling = (
      element: HTMLElement,
      size: { scrollWidth: number; clientWidth: number; scrollLeft: number },
    ) => {
      Object.defineProperty(element, 'scrollWidth', { configurable: true, value: size.scrollWidth })
      Object.defineProperty(element, 'clientWidth', { configurable: true, value: size.clientWidth })
      Object.defineProperty(element, 'scrollLeft', { configurable: true, value: size.scrollLeft })
      fireEvent.scroll(element)
    }

    const tabGroup = () => screen.getByRole('group', { name: 'versionTabs' })

    it('shows no arrows while all tabs fit', () => {
      renderTabBar()

      expect(screen.queryByRole('button', { name: 'scrollTabsLeft' })).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'scrollTabsRight' })).not.toBeInTheDocument()
    })

    it('shows an arrow to each side that has hidden tabs and scrolls by a page', () => {
      renderTabBar()
      const group = tabGroup()
      group.scrollBy = vi.fn()

      fakeScrolling(group, { scrollWidth: 600, clientWidth: 200, scrollLeft: 0 })
      expect(screen.queryByRole('button', { name: 'scrollTabsLeft' })).not.toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'scrollTabsRight' }))
      expect(group.scrollBy).toHaveBeenCalledWith({ left: 160, behavior: 'smooth' })

      fakeScrolling(group, { scrollWidth: 600, clientWidth: 200, scrollLeft: 400 })
      expect(screen.queryByRole('button', { name: 'scrollTabsRight' })).not.toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'scrollTabsLeft' }))
      expect(group.scrollBy).toHaveBeenLastCalledWith({ left: -160, behavior: 'smooth' })
    })

    it('scrolls the active tab into view', () => {
      const scrollIntoView = vi.fn()
      Element.prototype.scrollIntoView = scrollIntoView
      const sessions = [
        createMockSession({ id: 'session-1', name: 'Version 2.0.0' }),
        createMockSession({ id: 'session-2', name: 'Version 1.0.0' }),
      ]
      const { rerender, props } = renderTabBar({ sessions })
      scrollIntoView.mockClear()

      rerender(
        <ReadOnlyProvider isReadOnly={false}>
          <TabBar {...props} activeSessionId="session-2" />
        </ReadOnlyProvider>,
      )

      expect(scrollIntoView).toHaveBeenCalledWith({ block: 'nearest', inline: 'nearest' })
      expect(scrollIntoView.mock.contexts.at(-1)).toBe(screen.getByRole('button', { name: 'Version 1.0.0' }))
    })
  })
})
