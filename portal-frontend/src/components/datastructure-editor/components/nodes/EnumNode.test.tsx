import { fireEvent, render, screen } from '@testing-library/react'
import type { NodeProps } from '@xyflow/react'
import { ReactFlowProvider } from '@xyflow/react'
import { NextIntlClientProvider } from 'next-intl'

import messages from '@/messages/en.json'
import { enm } from '@/test-support/datastructureFixtures'

import { InvalidNodeIdsProvider } from '../../hooks/use-invalid-node-ids'
import { NodeExpansionProvider } from '../../hooks/use-node-expansion'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { EnumNode } from './EnumNode'

vi.mock('@xyflow/react', async importOriginal => ({
  ...(await importOriginal<typeof import('@xyflow/react')>()),
  useNodeId: () => 'node-e1',
}))

const renderNode = (isReadOnly = false, stereotype?: string, data = unitWith(stereotype)) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReactFlowProvider>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <NodeExpansionProvider>
            <InvalidNodeIdsProvider nodes={[]}>
              <EnumNode
                {...({
                  id: 'node-e1',
                  data,
                } as unknown as NodeProps)}
              />
            </InvalidNodeIdsProvider>
          </NodeExpansionProvider>
        </ReadOnlyProvider>
      </ReactFlowProvider>
    </NextIntlClientProvider>,
  )

const unitWith = (stereotype?: string) => {
  const { data } = enm('e1', 'Unit', ['CELSIUS', 'PERCENT', 'PPM'])
  return { ...data, element: { ...data.element, stereotype } }
}

const nodeStyle = (container: HTMLElement) =>
  container.querySelector('.datastructure-node')?.getAttribute('style') ?? ''

describe('EnumNode', () => {
  it('names its kind and collapses to its header', () => {
    renderNode()

    expect(screen.getByText('enumeration')).toBeInTheDocument()
    expect(screen.getByText('CELSIUS')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Collapse Unit' }))

    expect(screen.queryByText('CELSIUS')).not.toBeInTheDocument()
    expect(screen.getByText('Unit')).toBeInTheDocument()
  })

  it('shows only the names of its values, also when they carry a value', () => {
    const data = unitWith()
    const literals = data.element.literals.map(literal => ({ ...literal, value: literal.name }))
    renderNode(false, undefined, { ...data, element: { ...data.element, literals } })

    expect(screen.getByText('CELSIUS')).toBeInTheDocument()
    expect(screen.queryByText(/=/)).not.toBeInTheDocument()
  })

  it('is violet, and grey with a violet border when read-only', () => {
    const { container, unmount } = renderNode()
    expect(nodeStyle(container)).toContain('background: #efebfb')
    expect(nodeStyle(container)).toContain('border: 1.5px solid #8c7bd1')
    unmount()

    const readOnly = renderNode(true)
    expect(nodeStyle(readOnly.container)).toContain('background: #f4f4f5')
    expect(nodeStyle(readOnly.container)).toContain('border: 1.5px solid #8c7bd1')
  })

  it('names its kind once, also when the stereotype repeats it', () => {
    renderNode(false, '<<enumeration>>')

    expect(screen.getByText('enumeration')).toBeInTheDocument()
    expect(screen.queryByText('<<enumeration>>')).not.toBeInTheDocument()
  })

  it('shows a stereotype that differs from its kind', () => {
    renderNode(false, '<<codelist>>')

    expect(screen.getByText('<<codelist>>')).toBeInTheDocument()
  })
})
