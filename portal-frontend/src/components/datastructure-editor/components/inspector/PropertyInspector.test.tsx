import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { PropertyInspector } from './PropertyInspector'

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ selectedNode: null, selectedEdge: null }),
}))

const renderInspector = (isReadOnly: boolean) =>
  render(
    <ReadOnlyProvider isReadOnly={isReadOnly}>
      <PropertyInspector />
    </ReadOnlyProvider>,
  )

describe('PropertyInspector', () => {
  it.each([false, true])('starts open with read-only %s', isReadOnly => {
    renderInspector(isReadOnly)

    expect(screen.getByText('Properties')).toBeInTheDocument()
  })

  it('stays open when the editor becomes read-only', () => {
    const { rerender } = renderInspector(false)

    rerender(
      <ReadOnlyProvider isReadOnly>
        <PropertyInspector />
      </ReadOnlyProvider>,
    )

    expect(screen.getByText('Properties')).toBeInTheDocument()
  })

  it('can still be collapsed and expanded by hand', () => {
    renderInspector(true)

    fireEvent.click(screen.getByTitle('Collapse Inspector'))
    expect(screen.queryByText('Properties')).not.toBeInTheDocument()
    fireEvent.click(screen.getByTitle('Expand Inspector'))
    expect(screen.getByText('Properties')).toBeInTheDocument()
  })
})
