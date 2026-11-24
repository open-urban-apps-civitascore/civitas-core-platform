import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'
import { cls } from '@/test-support/datastructureFixtures'

import { useMultiSessionManager } from '../../hooks/use-multi-session-manager'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { createEmptyDiagram } from '../../services/diagramService'
import type { DatastructureNode } from '../../types/diagram'
import type { LoadedDiagramSession } from '../../types/session'
import { MultiSessionLayout } from '../layout/MultiSessionLayout'

vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructures: () => ({
    isLoading: false,
    data: { data: [{ sink: 'FROST', structures: [{ key: 'thing-tree', name: 'ThingTree' }] }] },
  }),
  useGetPublishedStructure: () => ({ data: undefined, isPlaceholderData: false, isError: false }),
}))

const sessionWith = (nodes: DatastructureNode[]): LoadedDiagramSession => ({
  id: 'version-1',
  name: 'Version 1.0.0',
  isLoaded: true,
  isDirty: false,
  dirtyFields: new Set(),
  lastModified: new Date(0),
  created: new Date(0),
  diagram: { ...createEmptyDiagram(), nodes },
})

const emptySession = sessionWith([])

interface RenderOptions {
  session?: LoadedDiagramSession
  hasEmptyState?: boolean
  isReadOnly?: boolean
}

const renderEditor = (options: RenderOptions = {}) => {
  const { session = emptySession, hasEmptyState = true, isReadOnly = false } = options

  const Editor = () => {
    const sessionManager = useMultiSessionManager({ initialSession: session })
    return (
      <MultiSessionLayout
        externalSessionManager={sessionManager}
        isMultiSessionMode
        hasEmptyState={hasEmptyState}
        datastructureId="12345"
      />
    )
  }

  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <QueryClientProvider client={new QueryClient()}>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <Editor />
        </ReadOnlyProvider>
      </QueryClientProvider>
    </NextIntlClientProvider>,
  )
}

const emptyState = () => screen.queryByText('No structure yet')
const propertiesPanel = () => screen.queryByRole('heading', { name: 'Properties' })

describe('EmptyCanvasState', () => {
  it('shows title, text and the three first actions in an empty version', () => {
    renderEditor()

    expect(emptyState()).toBeInTheDocument()
    expect(
      screen.getByText('Create a Class or Enumeration, import a file or load a standard structure.'),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Import' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'New Class' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'New Enumeration' })).toBeEnabled()
  })

  it('shows neither the bottom bar nor the properties panel in an empty version', () => {
    renderEditor()

    expect(screen.queryByTestId('bottomBar')).not.toBeInTheDocument()
    expect(propertiesPanel()).not.toBeInTheDocument()
  })

  it.each([
    ['New Class', 'class'],
    ['New Enumeration', 'enumeration'],
  ])('disappears with the first element from "%s" and shows bottom bar and properties panel', async (button, kind) => {
    const user = userEvent.setup()
    renderEditor()

    await user.click(screen.getByRole('button', { name: button }))

    expect(emptyState()).not.toBeInTheDocument()
    expect(screen.getByTestId('bottomBar')).toBeInTheDocument()
    expect(propertiesPanel()).toBeInTheDocument()
    expect(document.querySelectorAll(`.react-flow__node-${kind}`)).toHaveLength(1)
  })

  it('offers the file and the standard structures under "Import" and opens the file picker', async () => {
    const user = userEvent.setup()
    renderEditor()
    const click = vi.spyOn(screen.getByTestId('diagram-file-input') as HTMLInputElement, 'click')

    await user.click(screen.getByRole('button', { name: 'Import' }))
    expect(await screen.findByText('Standard structure')).toBeInTheDocument()
    await user.click(screen.getByText('From file …'))

    expect(click).toHaveBeenCalledTimes(1)
  })

  it('is not shown in a version with elements', () => {
    renderEditor({ session: sessionWith([cls('a', 'Station', [])] as unknown as DatastructureNode[]) })

    expect(emptyState()).not.toBeInTheDocument()
    expect(screen.getByTestId('bottomBar')).toBeInTheDocument()
    expect(propertiesPanel()).toBeInTheDocument()
  })

  it('is not shown without the empty state', () => {
    renderEditor({ hasEmptyState: false })

    expect(emptyState()).not.toBeInTheDocument()
    expect(screen.getByTestId('bottomBar')).toBeInTheDocument()
    expect(propertiesPanel()).toBeInTheDocument()
  })

  it('only informs in a read-only version', () => {
    renderEditor({ isReadOnly: true })

    expect(emptyState()).toBeInTheDocument()
    expect(screen.getByText('This version has no elements yet.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Import' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'New Class' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'New Enumeration' })).not.toBeInTheDocument()
  })
})
