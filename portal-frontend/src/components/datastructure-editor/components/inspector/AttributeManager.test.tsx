import type { DragEndEvent } from '@dnd-kit/react'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'

import type { Attribute, ClassElement } from '../../types/elements'
import { AttributeManager, reorderAttributes } from './AttributeManager'

const updateNode = vi.fn()
const readOnly = { isReadOnly: false }

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ updateNode }),
}))

vi.mock('../../hooks/use-read-only', () => ({
  useReadOnly: () => readOnly,
}))

// jsdom cannot drag: the provider hands its drag end to the test, the rows work without it.
const dragDrop = vi.hoisted(() => ({ onDragEnd: undefined as ((event: unknown) => void) | undefined }))
vi.mock('@dnd-kit/react', async importOriginal => ({
  ...(await importOriginal<typeof import('@dnd-kit/react')>()),
  DragDropProvider: ({ onDragEnd, children }: { onDragEnd: (event: unknown) => void; children: React.ReactNode }) => {
    dragDrop.onDragEnd = onDragEnd
    return children
  },
}))

const NODE_ID = 'node-1'

const elementWith = (attribute: Partial<Attribute>): ClassElement => ({
  id: 'elem-1',
  name: 'TrafficSensor',
  type: 'class',
  attributes: [{ id: 'a1', name: 'field', type: 'String', ...attribute }],
  operations: [],
})

const elementWithNames = (names: string[]): ClassElement => ({
  id: 'elem-1',
  name: 'TrafficSensor',
  type: 'class',
  attributes: names.map((name, index) => ({ id: `a${index}`, name, type: 'String' })),
  operations: [],
})

const renderManager = (element: ClassElement) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <AttributeManager nodeId={NODE_ID} element={element} />
    </NextIntlClientProvider>,
  )

// The row of the first attribute: name, type, multiplicity, primary key and delete.
const firstRow = () => screen.getByRole('textbox', { name: 'Name of attribute 1' }).closest('tr') as HTMLElement
const multiplicitySelect = () => within(firstRow()).getAllByRole('combobox')[1]
const primaryKey = () => screen.getByRole('checkbox', { name: 'Attribute 1 is the primary key' })

const chooseMultiplicity = (value: string) => {
  fireEvent.click(multiplicitySelect())
  fireEvent.click(screen.getByRole('option', { name: value }))
}

describe('AttributeManager table', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  it('names the number of attributes in the title and shows the columns', () => {
    renderManager(elementWithNames(['value', 'unit']))

    expect(screen.getByRole('heading', { name: 'Attributes · 2' })).toBeInTheDocument()
    expect(screen.getAllByRole('columnheader').map(header => header.textContent)).toEqual([
      'Move',
      'Name',
      'Type',
      'Mult.',
      'PK',
      'Delete attribute',
    ])
  })

  it('renames an attribute', () => {
    renderManager(elementWith({}))

    fireEvent.change(screen.getByRole('textbox', { name: 'Name of attribute 1' }), { target: { value: 'unit' } })

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', name: 'unit' })],
    })
  })

  it('deletes an attribute with the X at the end of its row', () => {
    renderManager(elementWithNames(['value', 'unit']))

    fireEvent.click(within(firstRow()).getByRole('button', { name: 'Delete attribute' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, { attributes: [expect.objectContaining({ name: 'unit' })] })
  })

  it('gives a new attribute the first free default name', () => {
    renderManager(elementWithNames(['neuesAttribut']))

    fireEvent.click(screen.getByRole('button', { name: 'Add attribute' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [
        expect.objectContaining({ name: 'neuesAttribut' }),
        expect.objectContaining({ name: 'neuesAttribut2' }),
      ],
    })
  })

  it('shows the duplicate error once and marks both names', () => {
    renderManager(elementWithNames(['value', 'value']))

    expect(screen.getAllByText(messages.datastructureEditor.nameValidation.duplicateAttribute)).toHaveLength(1)
    expect(screen.getByRole('textbox', { name: 'Name of attribute 1' })).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByRole('textbox', { name: 'Name of attribute 2' })).toHaveAttribute('aria-invalid', 'true')
  })

  it('shows no error for unique attribute names', () => {
    renderManager(elementWithNames(['value', 'unit']))

    expect(screen.queryByText(messages.datastructureEditor.nameValidation.duplicateAttribute)).not.toBeInTheDocument()
  })

  it('disables every field and button in read-only mode', () => {
    readOnly.isReadOnly = true
    renderManager(elementWith({ type: 'Point', meta: { gisInfo: { crs: 'EPSG:4326' } } }))

    expect(screen.getByRole('textbox', { name: 'Name of attribute 1' })).toBeDisabled()
    screen.getAllByRole('combobox').forEach(select => expect(select).toBeDisabled())
    expect(primaryKey()).toBeDisabled()
    expect(within(firstRow()).getByRole('button', { name: 'Delete attribute' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Add attribute' })).toBeDisabled()
  })
})

describe('AttributeManager multiplicity', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  it('displays an unset multiplicity as "1"', () => {
    renderManager(elementWith({ multiplicity: undefined }))
    expect(within(multiplicitySelect()).getByText('1')).toBeInTheDocument()
  })

  it('clears the field (writes undefined) when "1" is selected, keeping unset models intact', () => {
    renderManager(elementWith({ multiplicity: '0..*' }))
    chooseMultiplicity('1')

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity: undefined })],
    })
  })

  it('persists "0..*" verbatim when selected', () => {
    renderManager(elementWith({ multiplicity: undefined }))
    chooseMultiplicity('0..*')

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity: '0..*' })],
    })
  })

  it('surfaces a non-dropdown multiplicity ("*") as an extra option so it is not silently lost', () => {
    renderManager(elementWith({ multiplicity: '*' }))
    expect(within(multiplicitySelect()).getByText('*')).toBeInTheDocument()

    fireEvent.click(multiplicitySelect())
    expect(screen.getByRole('option', { name: '*' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: '1..*' })).toBeInTheDocument()
  })
})

describe('AttributeManager primary key', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  it('explains the abbreviations below the table', () => {
    renderManager(elementWith({}))
    const multiplicity = screen.getByText('Mult. = Multiplicity')
    const primaryKey = screen.getByText('PK = Primary key (on the node as {id})')
    // One line each, multiplicity first.
    expect(multiplicity.nextElementSibling).toBe(primaryKey)
  })

  it('enables the checkbox for an exactly-one attribute', () => {
    renderManager(elementWith({ multiplicity: '1' }))
    expect(primaryKey()).toBeEnabled()
  })

  it.each(['0..1', '1..*'])('disables the checkbox for a %s attribute', multiplicity => {
    renderManager(elementWith({ multiplicity }))
    expect(primaryKey()).toBeDisabled()
  })

  it.each([
    [true, true],
    [undefined, false],
  ])('shows isId %s as checked %s', (isId, isChecked) => {
    renderManager(elementWith({ isId }))
    if (isChecked) expect(primaryKey()).toBeChecked()
    else expect(primaryKey()).not.toBeChecked()
  })

  it.each([
    [false, true],
    [true, false],
  ])('toggles isId from %s to %s', (isId, expected) => {
    renderManager(elementWith({ isId }))
    fireEvent.click(primaryKey())

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', isId: expected })],
    })
  })

  it.each(['0..1', '1..*'])('clears isId when the multiplicity changes to %s', multiplicity => {
    renderManager(elementWith({ isId: true }))
    chooseMultiplicity(multiplicity)

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity, isId: false })],
    })
  })
})

describe('AttributeManager format', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  const formatSelect = () => screen.getByRole('combobox', { name: 'Format' })

  const openFormat = () => fireEvent.click(formatSelect())

  it('offers no format, uri and time for a String attribute, in a row of its own', () => {
    renderManager(elementWith({}))
    expect(formatSelect().closest('tr')).not.toBe(firstRow())
    expect(within(formatSelect()).getByText('None')).toBeInTheDocument()
    openFormat()
    expect(screen.getByRole('option', { name: 'URI (reference to an entity)' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Time' })).toBeInTheDocument()
  })

  it('hides the format for a type that is not String', () => {
    renderManager(elementWith({ type: 'Integer' }))
    expect(screen.queryByText('Format')).not.toBeInTheDocument()
  })

  it('writes format uri when it is selected, so a ref attribute becomes a Relationship', () => {
    renderManager(elementWith({ name: 'refDevice' }))
    openFormat()
    fireEvent.click(screen.getByRole('option', { name: 'URI (reference to an entity)' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', name: 'refDevice', format: 'uri' })],
    })
  })

  it('clears the format when no format is selected', () => {
    renderManager(elementWith({ format: 'uri' }))
    openFormat()
    fireEvent.click(screen.getByRole('option', { name: 'None' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', format: undefined })],
    })
  })

  it('clears the format when the type changes away from String', () => {
    renderManager(elementWith({ format: 'uri' }))
    fireEvent.click(within(firstRow()).getAllByRole('combobox')[0])
    fireEvent.click(screen.getByRole('option', { name: 'Integer' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', type: 'Integer', format: undefined })],
    })
  })

  it('shows a stored format outside the list as an extra option', () => {
    renderManager(elementWith({ format: 'email' }))
    expect(within(formatSelect()).getByText('email')).toBeInTheDocument()
  })
})

describe('AttributeManager CRS', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  const crsSelect = () => within(screen.getByText('CRS').closest('div') as HTMLElement).getByRole('combobox')

  const geometryElement = elementWith({ type: 'Point', meta: { gisInfo: { crs: 'EPSG:4326' } } })

  it('shows the CRS in its own row below a geometry attribute only', () => {
    const { unmount } = renderManager(elementWith({}))
    expect(screen.queryByText('CRS')).not.toBeInTheDocument()
    unmount()

    renderManager(geometryElement)
    expect(screen.getByText('CRS').closest('tr')).not.toBe(firstRow())
  })

  it('disables the CRS select in read-only mode', () => {
    readOnly.isReadOnly = true
    renderManager(geometryElement)

    expect(crsSelect()).toBeDisabled()
    fireEvent.click(crsSelect())
    expect(screen.queryByRole('option', { name: /EPSG:3857/ })).not.toBeInTheDocument()
    expect(within(crsSelect()).getByText(/EPSG:4326/)).toBeInTheDocument()
  })

  it('changes the CRS in edit mode', () => {
    renderManager(geometryElement)
    fireEvent.click(crsSelect())
    fireEvent.click(screen.getByRole('option', { name: /EPSG:3857/ }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', meta: { gisInfo: { crs: 'EPSG:3857' } } })],
    })
  })
})

describe('AttributeManager reordering', () => {
  const attributes = elementWithNames(['id', 'name', 'model']).attributes

  // The end of a drag of the first attribute onto the third.
  const dragEnd = (isCanceled: boolean) =>
    ({
      canceled: isCanceled,
      operation: { source: { id: 'a0', index: 2 }, target: { id: 'a2' }, canceled: isCanceled },
    }) as unknown as DragEndEvent

  it('moves the dragged attribute to where it was dropped', () => {
    expect(reorderAttributes(attributes, dragEnd(false))?.map(attribute => attribute.name)).toEqual([
      'name',
      'model',
      'id',
    ])
  })

  it('saves the new order of the attributes at the end of a drag', () => {
    updateNode.mockClear()
    renderManager(elementWithNames(['id', 'name', 'model']))

    dragDrop.onDragEnd?.(dragEnd(false))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [
        expect.objectContaining({ name: 'name' }),
        expect.objectContaining({ name: 'model' }),
        expect.objectContaining({ name: 'id' }),
      ],
    })
  })

  it('reports no new order when the drag is canceled', () => {
    expect(reorderAttributes(attributes, dragEnd(true))).toBeUndefined()
  })

  it('reports no new order when the attribute is dropped where it was', () => {
    const backInPlace = {
      canceled: false,
      operation: { source: { id: 'a0', index: 0 }, target: { id: 'a0' }, canceled: false },
    } as unknown as DragEndEvent

    expect(reorderAttributes(attributes, backInPlace)).toBeUndefined()
  })

  it.each([
    [false, 2],
    [true, 0],
  ])('has a handle to drag each row only when not read-only (read-only %s)', (isReadOnly, count) => {
    readOnly.isReadOnly = isReadOnly
    renderManager(elementWithNames(['value', 'unit']))

    expect(screen.queryAllByRole('button', { name: /^Move attribute \d$/ })).toHaveLength(count)
    readOnly.isReadOnly = false
  })
})

describe('AttributeManager additional types', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  const typeCombobox = () => within(firstRow()).getAllByRole('combobox')[0]

  it('offers every other primitive type for a primitive attribute', () => {
    renderManager(elementWith({ type: 'String' }))
    const group = screen.getByRole('group', { name: 'Also allowed types' })

    expect(within(group).queryByLabelText('String')).not.toBeInTheDocument()
    expect(within(group).getByLabelText('Number')).toBeInTheDocument()
    expect(within(group).getByLabelText('Boolean')).toBeInTheDocument()
  })

  it('adds a checked type in the order of the type list', () => {
    renderManager(elementWith({ type: 'String', additionalTypes: ['Number'] }))
    fireEvent.click(screen.getByLabelText('Boolean'))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', additionalTypes: ['Boolean', 'Number'] })],
    })
  })

  it('removes the last unchecked type completely', () => {
    renderManager(elementWith({ type: 'String', additionalTypes: ['Number'] }))
    fireEvent.click(screen.getByLabelText('Number'))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', additionalTypes: undefined })],
    })
  })

  it('offers no additional types for a geometry attribute', () => {
    renderManager(elementWith({ type: 'Point' }))

    expect(screen.queryByRole('group', { name: 'Also allowed types' })).not.toBeInTheDocument()
  })

  it('drops the additional types when the type changes to a geometry', () => {
    renderManager(elementWith({ type: 'String', additionalTypes: ['Number'] }))
    fireEvent.click(typeCombobox())
    fireEvent.click(screen.getByRole('option', { name: 'Point' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', type: 'Point', additionalTypes: undefined })],
    })
  })

  it('removes the new type from the additional types when the type changes to it', () => {
    renderManager(elementWith({ type: 'String', additionalTypes: ['Number', 'Boolean'] }))
    fireEvent.click(typeCombobox())
    fireEvent.click(screen.getByRole('option', { name: 'Number' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', type: 'Number', additionalTypes: ['Boolean'] })],
    })
  })

  it('disables the additional types in read-only mode', () => {
    readOnly.isReadOnly = true
    renderManager(elementWith({ type: 'String' }))

    expect(screen.getByLabelText('Number')).toBeDisabled()
  })

  it('marks a name that is the typed column of another attribute and explains it once', () => {
    renderManager({
      ...elementWith({}),
      attributes: [
        { id: 'a1', name: 'result', type: 'String', additionalTypes: ['Number'] },
        { id: 'a2', name: 'result_number', type: 'Number' },
      ],
    })

    expect(screen.getByRole('textbox', { name: 'Name of attribute 2' })).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByRole('textbox', { name: 'Name of attribute 1' })).toHaveAttribute('aria-invalid', 'false')
    expect(screen.getAllByText(/uses this name for its number or boolean column/)).toHaveLength(1)
  })
})
