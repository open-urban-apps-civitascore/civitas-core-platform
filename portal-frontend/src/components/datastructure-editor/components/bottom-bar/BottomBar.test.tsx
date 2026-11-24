import { fireEvent, render, screen, within } from '@testing-library/react'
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
  // n2 is a part of n1.
  useActiveDiagram: () => ({
    diagram: {
      nodes: [{ id: 'n1' }, { id: 'n2' }],
      edges: [{ id: 'e1', data: { relationship: { id: 'r1', type: 'composition', source: 'n2', target: 'n1' } } }],
    },
  }),
}))

// Shows which nodes the nodes on the canvas would render collapsed.
const CollapsedNodes = () => {
  const { isNodeCollapsed, collapsedBranchIds } = useNodeExpansion()
  return (
    <>
      <p data-testid="collapsedNodes">{['n1', 'n2'].filter(isNodeCollapsed).join(',')}</p>
      <p data-testid="collapsedBranches">{[...collapsedBranchIds].join(',')}</p>
    </>
  )
}

const renderBar = (isReadOnly = false) => {
  const onAddElement = vi.fn()
  const onImportFileClick = vi.fn()
  render(
    <ReactFlowProvider>
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <CanvasActionsProvider
          onImportFileClick={onImportFileClick}
          getSessionDiagram={() => null}
          mergeStructureIntoSession={() => false}
        >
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

  it('offers the file and the standard structures in the import menu', async () => {
    const { onImportFileClick } = renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'import' }))
    expect(await screen.findByText('import.standard')).toBeInTheDocument()
    await userEvent.click(screen.getByText('import.fromFile'))

    expect(onImportFileClick).toHaveBeenCalledTimes(1)
  })

  it('shows no tooltip over the open import menu', async () => {
    renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'import' }))
    const fromFile = await screen.findByRole('menuitem', { name: 'import.fromFile' })
    fireEvent.pointerMove(fromFile)
    fireEvent.focus(fromFile)

    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  })

  it('disables every entry in read-only mode without hiding it', () => {
    renderBar(true)

    expect(screen.getByRole('button', { name: 'addClass' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'addEnumeration' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'import' })).toBeDisabled()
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

  it.each([false, true])(
    'collapses and expands the branches of all containers, also with read-only %s',
    async isReadOnly => {
      renderBar(isReadOnly)
      const collapseBranches = screen.getByRole('button', { name: 'collapseBranches' })

      await userEvent.click(collapseBranches)
      expect(screen.getByTestId('collapsedBranches')).toHaveTextContent('n1')
      expect(collapseBranches).toHaveAttribute('aria-pressed', 'true')

      await userEvent.click(collapseBranches)
      expect(screen.getByTestId('collapsedBranches')).toBeEmptyDOMElement()
      expect(collapseBranches).toHaveAttribute('aria-pressed', 'false')
    },
  )

  it('shows only the icons on a narrow canvas and keeps the labels as button names', () => {
    renderBar()

    for (const label of ['addClass', 'addEnumeration', 'import', 'collapse', 'collapseBranches']) {
      const button = screen.getByRole('button', { name: label })
      expect(within(button).getByText(label)).toHaveClass('@max-3xl:sr-only')
    }
  })

  it('names the entry and explains it in the tooltip', async () => {
    renderBar()

    fireEvent.focus(screen.getByRole('button', { name: 'addClass' }).closest('[data-state]') as HTMLElement)

    const tooltip = await screen.findByRole('tooltip')
    expect(within(tooltip).getByText('addClass')).toBeInTheDocument()
    expect(within(tooltip).getByText('addClassHint')).toBeInTheDocument()
  })
})
