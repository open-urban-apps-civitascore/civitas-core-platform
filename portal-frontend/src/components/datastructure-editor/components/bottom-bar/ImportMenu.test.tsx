import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { StandardStructureImportProvider } from '../../hooks/use-standard-structure-import'
import type { DatastructureDiagram } from '../../types/diagram'
import { ImportMenu } from './ImportMenu'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
}))

const fitView = vi.hoisted(() => vi.fn())

vi.mock('@xyflow/react', () => ({
  useReactFlow: () => ({ fitView }),
}))

const mockState = vi.hoisted(() => ({
  activeSessionId: 'session-1' as string | null,
  structureDocument: undefined as Record<string, unknown> | undefined,
}))

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ activeSessionId: mockState.activeSessionId }),
}))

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
            { key: 'things', name: 'Things' },
          ],
        },
      ],
    },
  }),
  useGetPublishedStructure: () => ({
    data: mockState.structureDocument ? { data: mockState.structureDocument } : undefined,
    isPlaceholderData: false,
    isError: false,
  }),
}))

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

const renderMenu = (onImportFile?: () => void, isReadOnly = false, isDisabled?: boolean) => {
  const getSessionDiagram = vi.fn((_sessionId: string): DatastructureDiagram | null => emptyDiagram)
  const mergeStructureIntoSession = vi.fn(() => true)
  const renderElement = () => (
    <ReadOnlyProvider isReadOnly={isReadOnly}>
      <CanvasActionsProvider
        onImportFileClick={() => {}}
        getSessionDiagram={getSessionDiagram}
        mergeStructureIntoSession={mergeStructureIntoSession}
      >
        <StandardStructureImportProvider>
          <ImportMenu
            onImportFile={onImportFile}
            isDisabled={isDisabled}
            renderTrigger={({ isLoading, isDisabled }) => (
              <button type="button" disabled={isDisabled} data-loading={isLoading}>
                import.title
              </button>
            )}
          />
        </StandardStructureImportProvider>
      </CanvasActionsProvider>
    </ReadOnlyProvider>
  )
  const utils = render(renderElement())
  const rerenderMenu = () => utils.rerender(renderElement())
  return { ...utils, rerenderMenu, getSessionDiagram, mergeStructureIntoSession }
}

const selectThingTree = async (user: ReturnType<typeof userEvent.setup>) => {
  await user.click(screen.getByText('import.title'))
  // Keyboard, not the pointer: jsdom has no layout, and a pointer that leaves one submenu for the
  // next closes the first before the second opens.
  await user.click(await screen.findByText('import.standard'))
  ;(await screen.findByText('FROST')).focus()
  await user.keyboard('{ArrowRight}')
  ;(await screen.findByText('ThingTree')).focus()
  await user.keyboard('{Enter}')
}

describe('ImportMenu', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
    vi.clearAllMocks()
    mockState.activeSessionId = 'session-1'
    mockState.structureDocument = undefined
  })

  it('offers the file and the standard structures in one menu', async () => {
    const user = userEvent.setup()
    const onImportFile = vi.fn()
    renderMenu(onImportFile)

    await user.click(screen.getByText('import.title'))
    await user.click(await screen.findByText('import.fromFile'))

    expect(onImportFile).toHaveBeenCalledTimes(1)
  })

  it('lists the structures of a sink under the standard submenu, a structure without a version disabled', async () => {
    const user = userEvent.setup()
    renderMenu(vi.fn())

    await user.click(screen.getByText('import.title'))
    // Keyboard, not the pointer: jsdom has no layout, and a pointer that leaves one submenu for the
    // next closes the first before the second opens.
    await user.click(await screen.findByText('import.standard'))
    ;(await screen.findByText('FROST')).focus()
    await user.keyboard('{ArrowRight}')

    expect(await screen.findByText('ThingTree')).toBeInTheDocument()
    // Not published yet: there is no version to pin.
    expect(screen.getByText('Things').closest('[role="menuitem"]')).toHaveAttribute('aria-disabled', 'true')
  })

  it('disables the trigger with isDisabled', () => {
    renderMenu(vi.fn(), false, true)

    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('is shown but disabled in read-only mode', () => {
    renderMenu(vi.fn(), true)

    expect(screen.getByRole('button', { name: 'import.title' })).toBeDisabled()
  })

  it('disables its trigger and marks it as loading while the selected structure loads', async () => {
    const user = userEvent.setup()
    const { rerenderMenu } = renderMenu(vi.fn())
    expect(screen.getByRole('button', { name: 'import.title' })).toHaveAttribute('data-loading', 'false')

    await selectThingTree(user)

    const trigger = screen.getByRole('button', { name: 'import.title' })
    expect(trigger).toHaveAttribute('data-loading', 'true')
    expect(trigger).toBeDisabled()

    mockState.structureDocument = STATION_DOCUMENT
    rerenderMenu()
    expect(screen.getByRole('button', { name: 'import.title' })).toBeEnabled()
  })

  it('writes the structure into the session it was selected in, also after a tab switch', async () => {
    const user = userEvent.setup()
    const { rerenderMenu, getSessionDiagram, mergeStructureIntoSession } = renderMenu(vi.fn())

    await selectThingTree(user)
    mockState.activeSessionId = 'session-2'
    mockState.structureDocument = STATION_DOCUMENT
    rerenderMenu()

    expect(getSessionDiagram).toHaveBeenCalledWith('session-1')
    expect(mergeStructureIntoSession).toHaveBeenCalledTimes(1)
    expect(mergeStructureIntoSession).toHaveBeenCalledWith(
      'session-1',
      expect.objectContaining({ nodes: [expect.objectContaining({ id: expect.any(String) })] }),
    )
    expect(toast.success).toHaveBeenCalledWith('loaded')
  })

  it('writes nothing and warns when the session it was selected in is gone', async () => {
    const user = userEvent.setup()
    const { rerenderMenu, getSessionDiagram, mergeStructureIntoSession } = renderMenu(vi.fn())
    getSessionDiagram.mockReturnValue(null)

    await selectThingTree(user)
    mockState.structureDocument = STATION_DOCUMENT
    rerenderMenu()

    expect(mergeStructureIntoSession).not.toHaveBeenCalled()
    expect(toast.warning).toHaveBeenCalledWith('targetGone')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it('warns instead of reporting success when the session refuses the merge', async () => {
    const user = userEvent.setup()
    const { rerenderMenu, mergeStructureIntoSession } = renderMenu(vi.fn())
    mergeStructureIntoSession.mockReturnValue(false)

    await selectThingTree(user)
    mockState.structureDocument = STATION_DOCUMENT
    rerenderMenu()

    expect(mergeStructureIntoSession).toHaveBeenCalledTimes(1)
    expect(toast.warning).toHaveBeenCalledWith('targetReadOnly')
    expect(toast.success).not.toHaveBeenCalled()
  })

  it.each([
    ['moves the canvas to the loaded classes when the start session is still active', 'session-1', 1],
    ['leaves the canvas alone after a tab switch', 'session-2', 0],
  ])('%s', async (_case, laterActiveSessionId, fitViewCalls) => {
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => {
      callback(0)
      return 0
    })
    const user = userEvent.setup()
    const { rerenderMenu } = renderMenu(vi.fn())

    await selectThingTree(user)
    mockState.activeSessionId = laterActiveSessionId
    mockState.structureDocument = STATION_DOCUMENT
    rerenderMenu()

    expect(toast.success).toHaveBeenCalledWith('loaded')
    expect(fitView).toHaveBeenCalledTimes(fitViewCalls)
  })
})
