import { fireEvent, render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'

import { NodeHighlightProvider, useNodeHighlight } from '../../hooks/use-node-highlight'
import { ElementsAndReferencesSection } from './ElementsAndReferencesSection'

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ diagram: { nodes: [{ id: 'n1' }, { id: 'n2' }, { id: 'n3' }] } }),
}))

// Shows which nodes the canvas would highlight.
const HighlightedNodes = () => {
  const { highlightedNodeIds } = useNodeHighlight()
  return <p data-testid="highlightedNodes">{[...highlightedNodeIds].join(',')}</p>
}

const renderSection = (isInitiallyCollapsed?: boolean) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <NodeHighlightProvider>
        <ElementsAndReferencesSection isInitiallyCollapsed={isInitiallyCollapsed} />
        <HighlightedNodes />
      </NodeHighlightProvider>
    </NextIntlClientProvider>,
  )

describe('ElementsAndReferencesSection', () => {
  it('collapses and expands the local elements with a click on the title', () => {
    renderSection()
    const toggle = screen.getByRole('button', { name: 'Elements and References' })
    expect(toggle).toHaveAttribute('aria-expanded', 'true')

    fireEvent.click(toggle)
    expect(screen.queryByText('Local Elements')).not.toBeInTheDocument()

    fireEvent.click(toggle)
    expect(screen.getByText('Local Elements')).toBeInTheDocument()
  })

  it('starts collapsed when asked to', () => {
    renderSection(true)

    expect(screen.getByRole('button', { name: 'Elements and References' })).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByText('Local Elements')).not.toBeInTheDocument()
  })

  it('shows the number of local elements', () => {
    renderSection()

    expect(screen.getByRole('heading', { name: 'Elements and References' })).toBeInTheDocument()
    expect(screen.getByText('Local Elements').parentElement).toHaveTextContent('Local Elements3')
  })

  it('highlights all local elements while the group is hovered', () => {
    renderSection()
    const group = screen.getByText('Local Elements').parentElement as HTMLElement

    fireEvent.mouseEnter(group)
    expect(screen.getByTestId('highlightedNodes')).toHaveTextContent('n1,n2,n3')
    expect(group).toHaveStyle({ boxShadow: '0 0 0 5px rgba(45, 104, 168, 0.25)' })

    fireEvent.mouseLeave(group)
    expect(screen.getByTestId('highlightedNodes')).toBeEmptyDOMElement()
    expect(group.style.boxShadow).toBe('')
  })
})
