import { fireEvent, render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'

import type { DatastructureNode } from '../../types/diagram'
import type { DatastructureElement } from '../../types/elements'
import { NodePropertyEditor } from './NodePropertyEditor'

const updateNode = vi.fn()
const setRootNode = vi.fn()
let isReadOnly = false
let diagramNodes: DatastructureNode[] = []

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ diagram: { nodes: diagramNodes, edges: [] }, updateNode, setRootNode }),
}))

vi.mock('../../hooks/use-read-only', () => ({
  useReadOnly: () => ({ isReadOnly }),
}))

const validation = messages.datastructureEditor.nameValidation

const node = (element: Partial<DatastructureElement>): DatastructureNode =>
  ({
    id: 'node-1',
    type: 'class',
    position: { x: 0, y: 0 },
    data: {
      element: { id: 'elem-1', name: 'Thing', type: 'class', attributes: [], operations: [], ...element },
      label: 'Thing',
    },
  }) as unknown as DatastructureNode

const enumerationWith = (valueNames: string[], element: Partial<DatastructureElement> = {}) =>
  node({
    type: 'enumeration',
    name: 'Status',
    literals: valueNames.map((name, index) => ({ id: `l${index}`, name })),
    ...element,
  } as Partial<DatastructureElement>)

const renderEditor = (shownNode: DatastructureNode) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <NodePropertyEditor node={shownNode} />
    </NextIntlClientProvider>,
  )

const rootSwitch = () => screen.getByRole('switch', { name: 'Root class' })

beforeEach(() => {
  updateNode.mockClear()
  setRootNode.mockClear()
  isReadOnly = false
  diagramNodes = []
})

describe('NodePropertyEditor view', () => {
  it('shows one view without tabs, titled "Class"', () => {
    renderEditor(node({}))

    expect(screen.queryByRole('tab')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Basic' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Class' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Attributes · 0' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Relationships · 0' })).toBeInTheDocument()
  })

  it('titles an enumeration "Enumeration" and shows its values below, without relationships', () => {
    renderEditor(enumerationWith(['ACTIVE']))

    expect(screen.getByRole('heading', { name: 'Enumeration' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Values · 1' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: /Relationships/ })).not.toBeInTheDocument()
  })

  it('marks the name as required', () => {
    renderEditor(node({}))

    expect(screen.getByLabelText('Name*')).toHaveValue('Thing')
  })

  it.each([
    ['class', node({ documentation: 'A thing' })],
    ['enumeration', enumerationWith([], { documentation: 'A thing' })],
  ])('shows and changes the description of a %s', (_kind, shownNode) => {
    renderEditor(shownNode)

    expect(screen.getByLabelText('Description')).toHaveValue('A thing')
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Another thing' } })
    expect(updateNode).toHaveBeenCalledWith('node-1', { documentation: 'Another thing' })
  })

  it('clears the description when the field is emptied', () => {
    renderEditor(node({ documentation: 'A thing' }))

    fireEvent.change(screen.getByLabelText('Description'), { target: { value: '' } })
    expect(updateNode).toHaveBeenCalledWith('node-1', { documentation: undefined })
  })

  it('shows no read-only notice while the version can be edited', () => {
    renderEditor(node({}))

    expect(screen.queryByText(messages.datastructureEditor.inspector.readOnlyNotice)).not.toBeInTheDocument()
  })

  it('names a standard data structure as the reason in the read-only notice', () => {
    isReadOnly = true
    render(
      <NextIntlClientProvider locale="en" messages={messages}>
        <NodePropertyEditor node={node({})} readOnlyReason="standard" />
      </NextIntlClientProvider>,
    )

    expect(screen.getByText(messages.datastructureEditor.inspector.readOnlyNoticeStandard)).toBeInTheDocument()
    expect(screen.queryByText(messages.datastructureEditor.inspector.readOnlyNotice)).not.toBeInTheDocument()
  })

  it('disables every field and shows the notice in read-only mode', () => {
    isReadOnly = true
    renderEditor(node({}))

    // A field that cannot be changed is not marked as required.
    expect(screen.getByLabelText('Name')).toBeDisabled()
    expect(screen.getByLabelText('Description')).toBeDisabled()
    expect(rootSwitch()).toBeDisabled()
    expect(screen.getByText(messages.datastructureEditor.inspector.readOnlyNotice)).toBeInTheDocument()
  })
})

describe('NodePropertyEditor root switch', () => {
  it('has the hint below it', () => {
    renderEditor(node({}))

    expect(rootSwitch()).toHaveAccessibleDescription('The entry point of the schema.')
  })

  it('designates the node when switched on', () => {
    renderEditor(node({}))
    fireEvent.click(rootSwitch())
    expect(setRootNode).toHaveBeenCalledWith('node-1')
  })

  it('clears the designation entirely when switched off', () => {
    renderEditor(node({ isRoot: true }))
    expect(rootSwitch()).toBeChecked()
    fireEvent.click(rootSwitch())
    expect(setRootNode).toHaveBeenCalledWith(null)
  })

  it('is hidden for enumerations', () => {
    renderEditor(enumerationWith([]))
    expect(screen.queryByRole('switch')).not.toBeInTheDocument()
  })
})

describe('NodePropertyEditor name validation', () => {
  it('shows no error for a valid unique name', () => {
    renderEditor(node({}))
    expect(screen.getByLabelText('Name*')).toHaveAttribute('aria-invalid', 'false')
    expect(screen.queryByText(validation.invalidCharacters)).not.toBeInTheDocument()
  })

  it('shows the character error for a name with a space', () => {
    renderEditor(node({ name: 'Foo Bar' }))
    expect(screen.getByText(validation.invalidCharacters)).toBeInTheDocument()
    expect(screen.getByLabelText('Name*')).toHaveAttribute('aria-invalid', 'true')
  })

  it('shows the duplicate error when another class has the same name', () => {
    diagramNodes = [node({}), { ...node({}), id: 'node-2' } as DatastructureNode]
    renderEditor(node({}))
    expect(screen.getByText(validation.duplicateElement)).toBeInTheDocument()
  })

  it('shows the duplicate error on an enumeration named like a class', () => {
    const enumeration = enumerationWith([], { name: 'Thing' })
    diagramNodes = [enumeration, { ...node({}), id: 'node-2' } as DatastructureNode]
    renderEditor(enumeration)
    expect(screen.getByText(validation.duplicateElement)).toBeInTheDocument()
  })

  it('shows the required error for an empty name', () => {
    renderEditor(node({ name: '' }))
    expect(screen.getByText(validation.required)).toBeInTheDocument()
  })
})

describe('NodePropertyEditor enumeration values', () => {
  const valueField = (number: number) => screen.getByRole('textbox', { name: `Value ${number}` })

  it('shows one duplicate error below the values and marks both fields', () => {
    renderEditor(enumerationWith(['ACTIVE', 'ACTIVE', 'INACTIVE']))

    expect(screen.getAllByText(validation.duplicateEnumValue)).toHaveLength(1)
    expect(valueField(1)).toHaveAttribute('aria-invalid', 'true')
    expect(valueField(2)).toHaveAttribute('aria-invalid', 'true')
    expect(valueField(3)).toHaveAttribute('aria-invalid', 'false')
  })

  it('shows no error for unique value names', () => {
    renderEditor(enumerationWith(['ACTIVE', 'INACTIVE']))
    expect(screen.queryByText(validation.duplicateEnumValue)).not.toBeInTheDocument()
  })

  it('shows the error at an empty value', () => {
    renderEditor(enumerationWith(['ACTIVE', '']))

    expect(valueField(2)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText(validation.emptyEnumValue)).toBeInTheDocument()
  })

  it('renames a value', () => {
    renderEditor(enumerationWith(['ACTIVE']))

    fireEvent.change(valueField(1), { target: { value: 'ON' } })

    expect(updateNode).toHaveBeenCalledWith('node-1', { literals: [{ id: 'l0', name: 'ON' }] })
  })

  it('deletes a value with the bin', () => {
    renderEditor(enumerationWith(['ACTIVE', 'INACTIVE']))

    fireEvent.click(screen.getAllByRole('button', { name: 'Delete value' })[0])

    expect(updateNode).toHaveBeenCalledWith('node-1', { literals: [{ id: 'l1', name: 'INACTIVE' }] })
  })

  it('adds an empty value at the end and puts the focus into its field', () => {
    // Applies the update like the diagram does, so the new field appears.
    const EditorWithState = () => {
      const [shownNode, setShownNode] = useState(enumerationWith(['ACTIVE']))
      updateNode.mockImplementation((_nodeId, updates) =>
        setShownNode(previous => ({
          ...previous,
          data: { ...previous.data, element: { ...previous.data.element, ...updates } },
        })),
      )
      return <NodePropertyEditor node={shownNode} />
    }
    render(
      <NextIntlClientProvider locale="en" messages={messages}>
        <EditorWithState />
      </NextIntlClientProvider>,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Add value' }))

    expect(updateNode).toHaveBeenCalledWith('node-1', {
      literals: [{ id: 'l0', name: 'ACTIVE' }, expect.objectContaining({ name: '' })],
    })
    expect(screen.getByRole('heading', { name: 'Values · 2' })).toBeInTheDocument()
    expect(valueField(2)).toHaveFocus()
    updateNode.mockReset()
  })

  it('disables the values and their buttons in read-only mode', () => {
    isReadOnly = true
    renderEditor(enumerationWith(['ACTIVE']))

    expect(valueField(1)).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Delete value' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Add value' })).toBeDisabled()
  })

  it.each([
    { from: 'red', value: 'red', to: 'blue', expected: undefined },
    { from: '1', value: 1, to: '2', expected: 2 },
    { from: '1', value: 1, to: 'one', expected: undefined },
  ])('gives $from renamed to $to the value $expected', ({ from, value, to, expected }) => {
    renderEditor(
      node({
        type: 'enumeration',
        name: 'Status',
        literals: [{ id: 'l0', name: from, value }],
      } as Partial<DatastructureElement>),
    )
    fireEvent.change(valueField(1), { target: { value: to } })

    expect(updateNode).toHaveBeenCalledWith('node-1', { literals: [{ id: 'l0', name: to, value: expected }] })
  })
})
