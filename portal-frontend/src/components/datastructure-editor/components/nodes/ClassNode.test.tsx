import { fireEvent, render, screen } from '@testing-library/react'
import type { NodeProps } from '@xyflow/react'
import { ReactFlowProvider } from '@xyflow/react'
import { NextIntlClientProvider } from 'next-intl'

import messages from '@/messages/en.json'
import { cls } from '@/test-support/datastructureFixtures'
import { MARKUP_NAME } from '@/test-support/markup'

import { InvalidNodeIdsProvider } from '../../hooks/use-invalid-node-ids'
import { NodeExpansionProvider, useNodeExpansion } from '../../hooks/use-node-expansion'
import { NodeHighlightProvider, useNodeHighlight } from '../../hooks/use-node-highlight'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import type { DatastructureNode } from '../../types/diagram'
import { AbstractClassNode } from './AbstractClassNode'
import { ClassNode } from './ClassNode'

let nodeId: string | null = null
let diagramNodes: DatastructureNode[] = []

vi.mock('@xyflow/react', async importOriginal => ({
  ...(await importOriginal<typeof import('@xyflow/react')>()),
  useNodeId: () => nodeId,
}))

// Stands in for hovering "Local Elements" in the info panel.
const HighlightButton = () => {
  const { setHighlightedNodeIds } = useNodeHighlight()
  return (
    <>
      <button type="button" onClick={() => setHighlightedNodeIds(new Set(nodeId ? [nodeId] : []))}>
        highlight
      </button>
      <button type="button" onClick={() => setHighlightedNodeIds(new Set(['node-other']))}>
        highlight another
      </button>
    </>
  )
}

// Stands in for the "Collapse" entry of the bottom bar.
const CollapseAllButton = () => {
  const { setAllCollapsed } = useNodeExpansion()
  return (
    <button type="button" onClick={() => setAllCollapsed(true, nodeId ? [nodeId] : [])}>
      collapse all
    </button>
  )
}

interface RenderOptions {
  isSelected?: boolean
  isReadOnly?: boolean
  onParentClick?: () => void
}

const renderNode = (node: ReturnType<typeof cls>, options: RenderOptions = {}, Node = ClassNode) => {
  const { isSelected = false, isReadOnly = false, onParentClick } = options
  return render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <ReactFlowProvider>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <NodeExpansionProvider>
            <NodeHighlightProvider>
              <InvalidNodeIdsProvider nodes={diagramNodes}>
                <CollapseAllButton />
                <HighlightButton />
                <div onClick={onParentClick}>
                  <Node {...({ id: node.id, data: node.data, selected: isSelected } as unknown as NodeProps)} />
                </div>
              </InvalidNodeIdsProvider>
            </NodeHighlightProvider>
          </NodeExpansionProvider>
        </ReadOnlyProvider>
      </ReactFlowProvider>
    </NextIntlClientProvider>,
  )
}

const nodeStyle = (container: HTMLElement) =>
  container.querySelector('.datastructure-node')?.getAttribute('style') ?? ''

describe('ClassNode', () => {
  beforeEach(() => {
    nodeId = null
    diagramNodes = []
  })

  it('shows a class and an attribute name with markup characters as text', () => {
    const node = cls('c1', MARKUP_NAME, [{ id: 'a1', name: MARKUP_NAME }])

    const { container } = renderNode(node)

    expect(screen.getByText(MARKUP_NAME)).toBeInTheDocument()
    expect(screen.getByText(`${MARKUP_NAME}:`, { exact: false })).toBeInTheDocument()
    expect(container.querySelector('img')).toBeNull()
  })

  it.each([
    [{}, 'class'],
    [{ isRoot: true }, 'root class'],
  ])('names its kind in the header (%o)', (options, kind) => {
    renderNode(cls('c1', 'Sensor', [], options))

    expect(screen.getByText(kind)).toBeInTheDocument()
  })

  it.each([
    [{}, 'class', '500'],
    [{ isRoot: true }, 'root class', '700'],
  ])('writes the kind of a root class bolder than the kind of a class (%o)', (options, kind, fontWeight) => {
    renderNode(cls('c1', 'Sensor', [], options))

    expect(screen.getByText(kind)).toHaveStyle({ fontWeight })
  })

  it('uses the font of the app, not a monospace font', () => {
    const { container } = renderNode(cls('c1', 'Sensor', []))

    expect(nodeStyle(container)).not.toContain('font-family')
  })

  it('has only the line of the header above the attributes', () => {
    const { container } = renderNode(cls('c1', 'Sensor', [{ id: 'a1', name: 'value' }]))

    expect(container.querySelector('.node-section')?.getAttribute('style')).not.toContain('border')
  })

  it('writes the kind darker than the border, and in the text color when read-only', () => {
    const { unmount } = renderNode(cls('c1', 'Sensor', []))
    expect(screen.getByText('class')).toHaveStyle({ color: '#7d6620' })
    unmount()

    renderNode(cls('c1', 'Sensor', []), { isReadOnly: true })
    expect(screen.getByText('class')).not.toHaveStyle({ color: '#7d6620' })
  })

  it('names only a class "root class", another root element keeps its kind', () => {
    renderNode(cls('c1', 'Shape', [], { isRoot: true }), {}, AbstractClassNode)

    expect(screen.getByText('abstract class')).toBeInTheDocument()
    expect(screen.queryByText('root class')).not.toBeInTheDocument()
  })

  it('collapses to its header and expands again', () => {
    nodeId = 'node-c1'
    const node = cls('c1', 'Sensor', [
      { id: 'a1', name: 'value' },
      { id: 'a2', name: 'unit' },
    ])
    renderNode(node)

    fireEvent.click(screen.getByRole('button', { name: 'Collapse Sensor' }))

    expect(screen.queryByText('value:', { exact: false })).not.toBeInTheDocument()
    expect(screen.getByText('Sensor')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Expand Sensor' })).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(screen.getByRole('button', { name: 'Expand Sensor' }))

    expect(screen.getByText('value:', { exact: false })).toBeInTheDocument()
  })

  it('expands a single node again after all nodes were collapsed', () => {
    nodeId = 'node-c1'
    renderNode(cls('c1', 'Sensor', [{ id: 'a1', name: 'value' }]))

    fireEvent.click(screen.getByRole('button', { name: 'collapse all' }))
    expect(screen.queryByText('value:', { exact: false })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Expand Sensor' }))
    expect(screen.getByText('value:', { exact: false })).toBeInTheDocument()
  })

  it('does not pass the click on the chevron to the node', () => {
    nodeId = 'node-c1'
    const onParentClick = vi.fn()
    renderNode(cls('c1', 'Sensor', []), { onParentClick })

    const chevron = screen.getByRole('button', { name: 'Collapse Sensor' })
    fireEvent.click(chevron)

    expect(onParentClick).not.toHaveBeenCalled()
    expect(chevron).toHaveClass('nodrag')
  })

  it('passes a click on the header of a collapsed node to the node, so it can be selected', () => {
    nodeId = 'node-c1'
    const onParentClick = vi.fn()
    renderNode(cls('c1', 'Sensor', [{ id: 'a1', name: 'value' }]), { onParentClick })
    fireEvent.click(screen.getByRole('button', { name: 'Collapse Sensor' }))

    fireEvent.click(screen.getByText('Sensor'))

    expect(onParentClick).toHaveBeenCalledTimes(1)
  })

  it('has one handle on the left and one on the right, larger than the default', () => {
    const { container } = renderNode(cls('c1', 'Sensor', []))

    const handles = [...container.querySelectorAll<HTMLElement>('.react-flow__handle')]
    expect(handles.map(handle => handle.getAttribute('data-handleid'))).toEqual(['left', 'right'])
    handles.forEach(handle => expect(handle).toHaveStyle({ width: '7px', height: '7px' }))
  })

  it('is yellow, grey with a yellow border when read-only, and has a thicker blue border and a halo when selected', () => {
    const node = cls('c1', 'Sensor', [])

    const { container, unmount } = renderNode(node)
    expect(nodeStyle(container)).toContain('background: #fff2cc')
    expect(nodeStyle(container)).toContain('border: 1.5px solid #a88b3b')
    unmount()

    const readOnly = renderNode(node, { isReadOnly: true })
    expect(nodeStyle(readOnly.container)).toContain('background: #f4f4f5')
    expect(nodeStyle(readOnly.container)).toContain('border: 1.5px solid #a88b3b')
    readOnly.unmount()

    const selected = renderNode(node, { isSelected: true })
    expect(nodeStyle(selected.container)).toContain('border: 2px solid #2d68a8')
    expect(nodeStyle(selected.container)).toContain('box-shadow: 0 0 0 5px rgba(45, 104, 168, 0.25)')
  })

  it('has the halo of a selected node while it is highlighted, and keeps its own border', () => {
    nodeId = 'node-c1'
    const { container } = renderNode(cls('c1', 'Sensor', []))

    fireEvent.click(screen.getByRole('button', { name: 'highlight' }))

    expect(nodeStyle(container)).toContain('border: 1.5px solid #a88b3b')
    expect(nodeStyle(container)).toContain('box-shadow: 0 0 0 5px rgba(45, 104, 168, 0.25)')
  })

  it('shows no selection while a group is highlighted, also when it is not in the group', () => {
    nodeId = 'node-c1'
    const { container } = renderNode(cls('c1', 'Sensor', []), { isSelected: true })
    expect(nodeStyle(container)).toContain('box-shadow: 0 0 0 5px rgba(45, 104, 168, 0.25)')

    fireEvent.click(screen.getByRole('button', { name: 'highlight another' }))

    expect(nodeStyle(container)).toContain('border: 1.5px solid #a88b3b')
    expect(nodeStyle(container)).toContain('box-shadow: none')
  })

  it('has a red border when the name has invalid characters', () => {
    const node = cls('c1', 'Foo Bar', [])
    nodeId = node.id
    diagramNodes = [node as unknown as DatastructureNode]

    const { container } = renderNode(node)

    expect(nodeStyle(container)).toContain('var(--destructive)')
  })

  it('keeps the red border when read-only', () => {
    const node = cls('c1', 'Foo Bar', [])
    nodeId = node.id
    diagramNodes = [node as unknown as DatastructureNode]

    const { container } = renderNode(node, { isReadOnly: true })

    expect(nodeStyle(container)).toContain('var(--destructive)')
  })

  it('has a red border when another element has the same name', () => {
    const node = cls('c1', 'Sensor', [])
    nodeId = node.id
    diagramNodes = [node, cls('c2', 'Sensor', [])] as unknown as DatastructureNode[]

    const { container } = renderNode(node)

    expect(nodeStyle(container)).toContain('var(--destructive)')
  })

  it('has a red border when two attributes have the same name', () => {
    const node = cls('c1', 'Sensor', [
      { id: 'a1', name: 'value' },
      { id: 'a2', name: 'value' },
    ])
    nodeId = node.id
    diagramNodes = [node as unknown as DatastructureNode]

    const { container } = renderNode(node)

    expect(nodeStyle(container)).toContain('var(--destructive)')
  })

  it('keeps a visible selection shadow next to the red border', () => {
    const node = cls('c1', 'Foo Bar', [])
    nodeId = node.id
    diagramNodes = [node as unknown as DatastructureNode]

    const { container } = renderNode(node, { isSelected: true })

    expect(nodeStyle(container)).toContain('var(--destructive)')
    expect(nodeStyle(container)).toContain('rgba(45, 104, 168, 0.5)')
  })

  it('has no red border when the name is valid and unique', () => {
    const node = cls('c1', 'Sensor', [])
    nodeId = node.id
    diagramNodes = [node, cls('c2', 'Station', [])] as unknown as DatastructureNode[]

    const { container } = renderNode(node)

    expect(nodeStyle(container)).not.toContain('var(--destructive)')
  })
})
