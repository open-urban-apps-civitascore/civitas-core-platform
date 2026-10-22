import { fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { UMLAttribute, UMLClass } from '../../types/uml'
import { AttributeManager } from './AttributeManager'

const updateNode = vi.fn()
const readOnly = { isReadOnly: false }

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({ updateNode }),
}))

vi.mock('../../hooks/use-read-only', () => ({
  useReadOnly: () => readOnly,
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const NODE_ID = 'node-1'

const elementWith = (attribute: Partial<UMLAttribute>): UMLClass => ({
  id: 'elem-1',
  name: 'TrafficSensor',
  type: 'class',
  attributes: [{ id: 'a1', name: 'field', type: 'String', ...attribute }],
  operations: [],
})

// The Cardinality field is the only BasicSelect labelled "Cardinality"; scope all
// queries to its surrounding container to avoid the Type select.
const cardinalityField = () => screen.getByText('Cardinality').closest('div') as HTMLElement

const openCardinality = () => {
  const combobox = within(cardinalityField()).getByRole('combobox')
  fireEvent.click(combobox)
}

describe('AttributeManager cardinality dropdown', () => {
  beforeEach(() => updateNode.mockClear())

  it('displays an unset multiplicity as "1"', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: undefined })} />)
    expect(within(cardinalityField()).getByText('1')).toBeInTheDocument()
  })

  it('clears the field (writes undefined) when "1" is selected, keeping unset models intact', () => {
    // Start from a non-default value so selecting "1" is a real change Radix reports.
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: '0..*' })} />)
    openCardinality()
    // Two "1" nodes can exist (the live trigger value vs. the listbox option); pick the option.
    const option = screen.getByRole('option', { name: '1' })
    fireEvent.click(option)

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity: undefined })],
    })
  })

  it('persists "0..*" verbatim when selected', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: undefined })} />)
    openCardinality()
    fireEvent.click(screen.getByRole('option', { name: '0..*' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity: '0..*' })],
    })
  })

  it('surfaces a non-dropdown multiplicity ("*") as an extra option so it is not silently lost', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: '*' })} />)
    // The out-of-dropdown value is shown on the trigger rather than rendering blank.
    expect(within(cardinalityField()).getByText('*')).toBeInTheDocument()
    // ...and it remains selectable as its own option alongside the four standard values.
    openCardinality()
    expect(screen.getByRole('option', { name: '*' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: '1..*' })).toBeInTheDocument()
  })
})

describe('AttributeManager primary key', () => {
  beforeEach(() => updateNode.mockClear())

  it('shows the Primary Key checkbox for an exactly-one attribute', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: '1' })} />)
    expect(screen.getByText(/Primary Key/)).toBeInTheDocument()
  })

  it('hides the Primary Key checkbox for an optional (0..1) attribute', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: '0..1' })} />)
    expect(screen.queryByText(/Primary Key/)).not.toBeInTheDocument()
  })

  it('hides the Primary Key checkbox for a multivalued attribute', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ multiplicity: '1..*' })} />)
    expect(screen.queryByText(/Primary Key/)).not.toBeInTheDocument()
  })

  it('reflects isId in the checkbox checked state', () => {
    const { rerender } = render(<AttributeManager nodeId={NODE_ID} element={elementWith({ isId: true })} />)
    expect(screen.getByRole('checkbox', { name: /Primary Key/ })).toBeChecked()

    rerender(<AttributeManager nodeId={NODE_ID} element={elementWith({ isId: undefined })} />)
    expect(screen.getByRole('checkbox', { name: /Primary Key/ })).not.toBeChecked()
  })

  it('sets isId when the checkbox is checked', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ isId: false })} />)
    fireEvent.click(screen.getByRole('checkbox', { name: /Primary Key/ }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', isId: true })],
    })
  })

  it('clears isId when the checkbox is unchecked', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ isId: true })} />)
    fireEvent.click(screen.getByRole('checkbox', { name: /Primary Key/ }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', isId: false })],
    })
  })

  it.each(['0..1', '1..*'])('clears isId when the cardinality changes to %s', cardinality => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ isId: true })} />)
    const combobox = within(cardinalityField()).getByRole('combobox')
    fireEvent.click(combobox)
    fireEvent.click(screen.getByRole('option', { name: cardinality }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', multiplicity: cardinality, isId: false })],
    })
  })
})

describe('AttributeManager attribute names', () => {
  beforeEach(() => updateNode.mockClear())

  const elementWithNames = (names: string[]): UMLClass => ({
    id: 'elem-1',
    name: 'TrafficSensor',
    type: 'class',
    attributes: names.map((name, index) => ({ id: `a${index}`, name, type: 'String' })),
    operations: [],
  })

  it('shows the duplicate error when two attributes have the same name', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWithNames(['value', 'value'])} />)
    expect(screen.getAllByText('duplicateAttribute')).toHaveLength(2)
  })

  it('shows no error for unique attribute names', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWithNames(['value', 'unit'])} />)
    expect(screen.queryByText('duplicateAttribute')).not.toBeInTheDocument()
  })

  it('gives a new attribute the first free default name', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWithNames(['neuesAttribut'])} />)
    fireEvent.click(screen.getByText('Add Attribute'))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [
        expect.objectContaining({ name: 'neuesAttribut' }),
        expect.objectContaining({ name: 'neuesAttribut2' }),
      ],
    })
  })
})

describe('AttributeManager format', () => {
  beforeEach(() => updateNode.mockClear())

  // The translation mock returns the key, so the Format field is labelled "label".
  const formatField = () => screen.getByText('label').closest('div') as HTMLElement

  const openFormat = () => fireEvent.click(within(formatField()).getByRole('combobox'))

  it('offers no format, uri and time for a String attribute', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({})} />)
    expect(within(formatField()).getByText('none')).toBeInTheDocument()
    openFormat()
    expect(screen.getByRole('option', { name: 'uri' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'time' })).toBeInTheDocument()
  })

  it('hides the format for a type that is not String', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ type: 'Integer' })} />)
    expect(screen.queryByText('label')).not.toBeInTheDocument()
  })

  it('writes format uri when it is selected, so a ref attribute becomes a Relationship', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ name: 'refDevice' })} />)
    openFormat()
    fireEvent.click(screen.getByRole('option', { name: 'uri' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', name: 'refDevice', format: 'uri' })],
    })
  })

  it('clears the format when no format is selected', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ format: 'uri' })} />)
    openFormat()
    fireEvent.click(screen.getByRole('option', { name: 'none' }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', format: undefined })],
    })
  })

  it('links the format label to its select, so assistive technology reads the label (R-32)', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({})} />)
    expect(screen.getByLabelText('label')).toBe(within(formatField()).getByRole('combobox'))
  })

  it('shows a stored format outside the list as an extra option', () => {
    render(<AttributeManager nodeId={NODE_ID} element={elementWith({ format: 'email' })} />)
    expect(within(formatField()).getByText('email')).toBeInTheDocument()
  })
})

describe('AttributeManager CRS', () => {
  beforeEach(() => {
    updateNode.mockClear()
    readOnly.isReadOnly = false
  })

  const crsCombobox = () => within(screen.getByText('CRS').closest('div') as HTMLElement).getByRole('combobox')

  const geometryElement = elementWith({ type: 'Point', meta: { gisInfo: { crs: 'EPSG:4326' } } })

  it('disables the CRS select in read-only mode', () => {
    readOnly.isReadOnly = true
    render(<AttributeManager nodeId={NODE_ID} element={geometryElement} />)

    expect(crsCombobox()).toBeDisabled()
    fireEvent.click(crsCombobox())
    fireEvent.keyDown(crsCombobox(), { key: 'Enter' })
    expect(screen.queryByRole('option', { name: /EPSG:3857/ })).not.toBeInTheDocument()
    expect(within(crsCombobox()).getByText(/EPSG:4326/)).toBeInTheDocument()
  })

  it('changes the CRS in edit mode', () => {
    render(<AttributeManager nodeId={NODE_ID} element={geometryElement} />)
    fireEvent.click(crsCombobox())
    fireEvent.click(screen.getByRole('option', { name: /EPSG:3857/ }))

    expect(updateNode).toHaveBeenCalledWith(NODE_ID, {
      attributes: [expect.objectContaining({ id: 'a1', meta: { gisInfo: { crs: 'EPSG:3857' } } })],
    })
  })
})
