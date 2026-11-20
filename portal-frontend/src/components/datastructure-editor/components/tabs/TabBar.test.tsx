import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import type { LoadedDiagramSession } from '../../types/session'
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
    canCloseSessions: true,
    isNewVersionDisabled: false,
    onSelectSession: vi.fn(),
    onCloseSession: vi.fn(),
    onImportClick: vi.fn(),
    onExportClick: vi.fn(),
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

  it('renders Import and Export buttons when callbacks are provided', () => {
    renderTabBar()

    expect(screen.getByText('import.title')).toBeInTheDocument()
    expect(screen.getByText('export.title')).toBeInTheDocument()
  })

  it('calls onImportClick when choosing the file in the Import menu', async () => {
    const user = userEvent.setup()
    const { props } = renderTabBar()

    await user.click(screen.getByRole('button', { name: 'import.title' }))
    await user.click(await screen.findByText('import.fromFile'))
    expect(props.onImportClick).toHaveBeenCalledTimes(1)
  })

  it('enables Import and Export when the active session is loaded', () => {
    renderTabBar()

    expect(screen.getByRole('button', { name: 'import.title' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'export.title' })).toBeEnabled()
  })

  it('disables Import and Export when the active session is not loaded', () => {
    renderTabBar({ isActiveSessionLoaded: false })

    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'export.title' })).toBeDisabled()
  })

  it('calls onExportClick when clicking the Export button', () => {
    const { props } = renderTabBar()

    fireEvent.click(screen.getByText('export.title'))
    expect(props.onExportClick).toHaveBeenCalledTimes(1)
  })

  it('shows the Import button disabled in read-only mode while keeping the Export button enabled', () => {
    renderTabBar({}, true)

    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'export.title' })).toBeEnabled()
  })

  it('does not render session tabs when isMultiSessionMode is false', () => {
    renderTabBar({ isMultiSessionMode: false, sessions: [createMockSession({ name: 'SchoolModel' })] })

    expect(screen.queryByText('SchoolModel')).not.toBeInTheDocument()
    expect(screen.getByText('import.title')).toBeInTheDocument()
    expect(screen.getByText('export.title')).toBeInTheDocument()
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

  it('offers no button to add a tab', () => {
    renderTabBar({ sessions: [createMockSession({ name: 'Version 1.0.0' })] })

    expect(screen.getAllByRole('button').map(button => button.getAttribute('title'))).toEqual([
      'Close tab',
      'import.title',
      'export.file',
    ])
  })
})
