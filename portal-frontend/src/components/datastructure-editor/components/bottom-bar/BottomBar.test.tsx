import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ReactFlowProvider } from '@xyflow/react'
import { describe, expect, it, vi } from 'vitest'

import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { NodeExpansionProvider, useNodeExpansion } from '../../hooks/use-node-expansion'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { BottomBar } from './BottomBar'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ diagram: { nodes: [{ id: 'n1' }, { id: 'n2' }] } }),
}))

// Shows which nodes the nodes on the canvas would render collapsed.
const CollapsedNodes = () => {
  const { isNodeCollapsed } = useNodeExpansion()
  return <p data-testid="collapsedNodes">{['n1', 'n2'].filter(isNodeCollapsed).join(',')}</p>
}

const renderBar = (isReadOnly = false) => {
  const onAddElement = vi.fn()
  const onImportFileClick = vi.fn()
  render(
    <ReactFlowProvider>
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <CanvasActionsProvider onImportFileClick={onImportFileClick}>
          <NodeExpansionProvider>
            <BottomBar onAddElement={onAddElement} />
            <CollapsedNodes />
          </NodeExpansionProvider>
        </CanvasActionsProvider>
      </ReadOnlyProvider>
    </ReactFlowProvider>,
  )
  return { onAddElement, onImportFileClick }
}

describe('BottomBar', () => {
  it('adds a class and an enumeration', async () => {
    const { onAddElement } = renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'addClass' }))
    await userEvent.click(screen.getByRole('button', { name: 'addEnumeration' }))

    expect(onAddElement.mock.calls).toEqual([['class'], ['enumeration']])
  })

  it('opens the file dialog from the import button', async () => {
    const { onImportFileClick } = renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'importFile' }))

    expect(onImportFileClick).toHaveBeenCalledTimes(1)
  })

  it('disables every entry in read-only mode without hiding it', () => {
    renderBar(true)

    expect(screen.getByRole('button', { name: 'addClass' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'addEnumeration' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'importFile' })).toBeDisabled()
  })

  it.each([false, true])('collapses and expands all nodes, also with read-only %s', async isReadOnly => {
    renderBar(isReadOnly)
    const collapse = screen.getByRole('button', { name: 'collapse' })

    await userEvent.click(collapse)
    expect(screen.getByTestId('collapsedNodes')).toHaveTextContent('n1,n2')
    expect(collapse).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(collapse)
    expect(screen.getByTestId('collapsedNodes')).toBeEmptyDOMElement()
    expect(collapse).toHaveAttribute('aria-pressed', 'false')
  })
})
