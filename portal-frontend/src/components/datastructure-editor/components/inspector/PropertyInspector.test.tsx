import { fireEvent, render, screen } from '@testing-library/react'
import { ReactFlowProvider } from '@xyflow/react'
import { NextIntlClientProvider } from 'next-intl'
import { afterEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { PropertyInspector } from './PropertyInspector'

let selectedEdge: { id: string } | null = null

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ selectedNode: null, selectedEdge }),
}))

// Only the open panel is checked, not the form of the relation.
vi.mock('./EdgePropertyEditor', () => ({ EdgePropertyEditor: () => <div /> }))

const withProviders = (isReadOnly: boolean) => (
  <NextIntlClientProvider locale="en" messages={messages}>
    <ReadOnlyProvider isReadOnly={isReadOnly}>
      <PropertyInspector />
    </ReadOnlyProvider>
  </NextIntlClientProvider>
)

const renderInspector = (isReadOnly: boolean) => render(withProviders(isReadOnly), { wrapper: ReactFlowProvider })

describe('PropertyInspector', () => {
  afterEach(() => {
    selectedEdge = null
  })

  it.each([false, true])('starts open with read-only %s', isReadOnly => {
    renderInspector(isReadOnly)

    expect(screen.getByRole('heading', { name: 'Properties' })).toBeInTheDocument()
  })

  it('shows the read-only badge only in read-only mode', () => {
    const { rerender } = renderInspector(false)
    expect(screen.queryByText('Read-only')).not.toBeInTheDocument()

    rerender(withProviders(true))
    expect(screen.getByText('Read-only')).toBeInTheDocument()
  })

  it('stays open when the editor becomes read-only', () => {
    const { rerender } = renderInspector(false)

    rerender(withProviders(true))

    expect(screen.getByRole('heading', { name: 'Properties' })).toBeInTheDocument()
  })

  it('says that no element is selected', () => {
    renderInspector(false)

    expect(screen.getByText('No element selected')).toBeInTheDocument()
  })

  it('can still be collapsed and expanded by hand', () => {
    renderInspector(true)

    fireEvent.click(screen.getByRole('button', { name: messages.datastructureEditor.sidePanel.collapseProperties }))
    expect(screen.queryByRole('heading', { name: 'Properties' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: messages.datastructureEditor.sidePanel.expandProperties }))
    expect(screen.getByRole('heading', { name: 'Properties' })).toBeInTheDocument()
  })

  const collapse = () =>
    fireEvent.click(screen.getByRole('button', { name: messages.datastructureEditor.sidePanel.collapseProperties }))
  const isOpen = () => screen.queryByRole('heading', { name: 'Properties' }) !== null

  it('opens the collapsed panel for each relation that is selected', () => {
    const { rerender } = renderInspector(false)
    collapse()

    selectedEdge = { id: 'edge-1' }
    rerender(withProviders(false))
    expect(isOpen()).toBe(true)

    collapse()
    selectedEdge = { id: 'edge-2' }
    rerender(withProviders(false))
    expect(isOpen()).toBe(true)
  })

  it('stays collapsed when it is collapsed while a relation is selected', () => {
    selectedEdge = { id: 'edge-1' }
    const { rerender } = renderInspector(false)

    collapse()
    rerender(withProviders(false))

    expect(isOpen()).toBe(false)
  })
})
