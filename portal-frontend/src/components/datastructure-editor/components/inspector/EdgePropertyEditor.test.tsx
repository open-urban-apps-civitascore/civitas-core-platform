import { fireEvent, render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { useState } from 'react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'

import { retypedEdge, reversedEdge } from '../../services/diagramService'
import type { DatastructureDiagram, DatastructureEdge } from '../../types/diagram'
import type { ElementType, Relationship } from '../../types/elements'
import { EdgePropertyEditor } from './EdgePropertyEditor'

const updateEdge = vi.fn()
const reverseEdge = vi.fn()
const changeRelationshipType = vi.fn()
const deleteEdges = vi.fn()
const clearNewEdgeId = vi.fn()
let isReadOnly = false
let newEdgeId: string | null = null

vi.mock('sonner', () => ({ toast: { success: vi.fn() } }))

const node = (id: string, type: ElementType) => ({
  id,
  type,
  position: { x: 0, y: 0 },
  data: { element: { id, name: id, type, attributes: [], operations: [] }, label: id },
})

const diagram = {
  nodes: [node('Quality', 'enumeration'), node('Station', 'class'), node('Sensor', 'class')],
  edges: [],
} as unknown as DatastructureDiagram

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({
    diagram,
    updateEdge,
    reverseEdge,
    changeRelationshipType,
    deleteEdges,
    newEdgeId,
    clearNewEdgeId,
  }),
}))

vi.mock('../../hooks/use-read-only', () => ({
  useReadOnly: () => ({ isReadOnly }),
}))

const relation = messages.datastructureEditor.inspector.relation

const edge = (source: string, target: string, relationship: Partial<Relationship> = {}): DatastructureEdge =>
  ({
    id: 'edge-1',
    source,
    target,
    type: relationship.type ?? 'composition',
    data: {
      relationship: { id: 'rel-1', type: 'composition', source, target, ...relationship },
      label: '',
    },
  }) as unknown as DatastructureEdge

// A station contains sensors: the part is the edge source, the whole the edge target.
const sensorsOfStation = (relationship: Partial<Relationship> = {}) => edge('Sensor', 'Station', relationship)
const sensorInheritsFromStation = () => edge('Sensor', 'Station', { type: 'inheritance' })

const renderEditor = (shownEdge: DatastructureEdge) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <EdgePropertyEditor edge={shownEdge} />
    </NextIntlClientProvider>,
  )

const typeOptions = () => {
  fireEvent.click(screen.getByRole('combobox', { name: 'Relation type *' }))
  return screen.getAllByRole('option').map(option => option.textContent)
}

beforeEach(() => {
  updateEdge.mockClear()
  reverseEdge.mockClear()
  changeRelationshipType.mockClear()
  deleteEdges.mockClear()
  clearNewEdgeId.mockClear()
  newEdgeId = null
  vi.mocked(toast.success).mockClear()
  isReadOnly = false
})

describe('EdgePropertyEditor type', () => {
  it('offers both types between two classes', () => {
    renderEditor(sensorsOfStation())

    expect(typeOptions()).toEqual(['Inheritance', 'Composition'])
  })

  it('does not offer inheritance for a composition between an enumeration and a class', () => {
    renderEditor(edge('Quality', 'Station'))

    expect(typeOptions()).toEqual(['Composition'])
  })

  it('changes the type', () => {
    renderEditor(sensorsOfStation())

    fireEvent.click(screen.getByRole('combobox', { name: 'Relation type *' }))
    fireEvent.click(screen.getByRole('option', { name: 'Inheritance' }))

    expect(changeRelationshipType).toHaveBeenCalledWith('edge-1', 'inheritance')
  })

  it.each([
    ['a composition becomes an inheritance', sensorsOfStation(), 'inheritance', 'Station inherits from Sensor.'],
    ['an inheritance becomes a composition', sensorInheritsFromStation(), 'composition', 'Sensor contains Station.'],
  ] as const)('keeps the element that is read first when %s', (_case, shownEdge, type, sentence) => {
    renderEditor(retypedEdge(shownEdge, type))

    expect(screen.getByText(sentence)).toBeInTheDocument()
  })

  it('has no field for a name', () => {
    renderEditor(sensorsOfStation({ name: 'measures' }))

    expect(screen.queryByLabelText('Name')).not.toBeInTheDocument()
    expect(screen.queryByDisplayValue('measures')).not.toBeInTheDocument()
  })
})

describe('EdgePropertyEditor direction', () => {
  it('reads a composition from the whole to its part', () => {
    renderEditor(sensorsOfStation())

    expect(screen.getByText('Whole')).toBeInTheDocument()
    expect(screen.getByText('Part')).toBeInTheDocument()
    expect(screen.getByTestId('relationFrom')).toHaveTextContent('Station')
    expect(screen.getByTestId('relationTo')).toHaveTextContent('Sensor')
    expect(screen.getByText('Station contains Sensor.')).toBeInTheDocument()
  })

  it('reads an inheritance from the specialization to its base, with the hint and without cardinality', () => {
    renderEditor(sensorInheritsFromStation())

    expect(screen.getByText('Specialization')).toBeInTheDocument()
    expect(screen.getByText('Base')).toBeInTheDocument()
    expect(screen.getByTestId('relationFrom')).toHaveTextContent('Sensor')
    expect(screen.getByTestId('relationTo')).toHaveTextContent('Station')
    expect(screen.getByText('Sensor inherits from Station.')).toBeInTheDocument()
    expect(screen.getByText(relation.inheritanceHint)).toBeInTheDocument()
    expect(screen.queryByLabelText('Cardinality')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Role')).not.toBeInTheDocument()
  })

  it('swaps the direction', () => {
    renderEditor(sensorsOfStation())

    fireEvent.click(screen.getByRole('button', { name: 'Swap direction' }))

    expect(reverseEdge).toHaveBeenCalledWith('edge-1')
  })

  it('shows the new direction after the swap', () => {
    // Applies the swap like the diagram does.
    const EditorWithState = () => {
      const [shownEdge, setShownEdge] = useState(sensorsOfStation())
      reverseEdge.mockImplementation(() => setShownEdge(previous => reversedEdge(previous)))
      return <EdgePropertyEditor edge={shownEdge} />
    }
    render(
      <NextIntlClientProvider locale="en" messages={messages}>
        <EditorWithState />
      </NextIntlClientProvider>,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Swap direction' }))

    expect(screen.getByTestId('relationFrom')).toHaveTextContent('Sensor')
    expect(screen.getByTestId('relationTo')).toHaveTextContent('Station')
    expect(screen.getByText('Sensor contains Station.')).toBeInTheDocument()
    reverseEdge.mockReset()
  })

  it.each([
    ['Sensor', 'Swap direction'],
    ['Quality', relation.swapNotAllowed],
  ])('explains the swap button in a tooltip (part %s)', async (part, tooltip) => {
    renderEditor(edge(part, 'Station'))

    fireEvent.focus(screen.getByRole('button', { name: 'Swap direction' }).closest('[data-state]') as HTMLElement)

    expect(await screen.findByRole('tooltip')).toHaveTextContent(tooltip)
  })

  it('cannot swap when the other direction is not allowed', () => {
    // Swapped, the enumeration would be the whole of the composition.
    renderEditor(edge('Quality', 'Station'))

    expect(screen.getByRole('button', { name: 'Swap direction' })).toBeDisabled()
  })
})

describe('EdgePropertyEditor for a relation of a class to itself', () => {
  it('offers only composition and cannot swap, without explaining another direction', () => {
    renderEditor(edge('Station', 'Station'))

    const swap = screen.getByRole('button', { name: 'Swap direction' })
    expect(swap).toBeDisabled()
    expect(swap.closest('[data-slot="tooltip-trigger"]')).toBeNull()
    expect(typeOptions()).toEqual(['Composition'])
  })

  it('offers only optional cardinalities', () => {
    renderEditor(edge('Station', 'Station', { sourceMultiplicity: '0..1' }))

    fireEvent.click(screen.getByRole('combobox', { name: 'Cardinality' }))

    expect(screen.getAllByRole('option').map(option => option.textContent)).toEqual(['0..1', '*'])
  })

  it('keeps an imported required cardinality visible', () => {
    renderEditor(edge('Station', 'Station', { sourceMultiplicity: '1' }))

    fireEvent.click(screen.getByRole('combobox', { name: 'Cardinality' }))

    expect(screen.getAllByRole('option').map(option => option.textContent)).toEqual(['0..1', '*', '1'])
  })

  it('offers no other type for an enumeration related to itself', () => {
    renderEditor(edge('Quality', 'Quality', { type: 'inheritance' }))

    expect(typeOptions()).toEqual(['Inheritance'])
  })
})

describe('EdgePropertyEditor composition', () => {
  it('has only the section of the part, with cardinality, role and both hints', () => {
    renderEditor(sensorsOfStation())

    expect(screen.getByRole('heading', { name: 'Part · Target' })).toBeInTheDocument()
    expect(screen.queryByText(/Whole · Source/)).not.toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Cardinality' })).toHaveTextContent('–')
    expect(screen.getByLabelText('Role')).toHaveAttribute('placeholder', 'optional')
    expect(screen.getByText(relation.cardinalityHint)).toBeInTheDocument()
    expect(screen.getByText(relation.roleHint)).toBeInTheDocument()
  })

  it('writes the cardinality and the role to the end of the part', () => {
    renderEditor(sensorsOfStation())

    fireEvent.click(screen.getByRole('combobox', { name: 'Cardinality' }))
    fireEvent.click(screen.getByRole('option', { name: '1..*' }))
    fireEvent.change(screen.getByLabelText('Role'), { target: { value: 'sensors' } })

    expect(updateEdge).toHaveBeenCalledWith('edge-1', { sourceMultiplicity: '1..*' })
    expect(updateEdge).toHaveBeenCalledWith('edge-1', { sourceRole: 'sensors' })
  })

  it('shows the stored cardinality and role of the part', () => {
    renderEditor(sensorsOfStation({ sourceMultiplicity: '0..1', sourceRole: 'sensor', targetRole: 'station' }))

    expect(screen.getByRole('combobox', { name: 'Cardinality' })).toHaveTextContent('0..1')
    expect(screen.getByLabelText('Role')).toHaveValue('sensor')
  })

  it('keeps an imported cardinality that is not in the list', () => {
    renderEditor(sensorsOfStation({ sourceMultiplicity: '2..*' }))

    expect(screen.getByRole('combobox', { name: 'Cardinality' })).toHaveTextContent('2..*')
  })

  it('clears the cardinality with "–"', () => {
    renderEditor(sensorsOfStation({ sourceMultiplicity: '0..1' }))

    fireEvent.click(screen.getByRole('combobox', { name: 'Cardinality' }))
    fireEvent.click(screen.getByRole('option', { name: '–' }))

    expect(updateEdge).toHaveBeenCalledWith('edge-1', { sourceMultiplicity: undefined })
  })
})

describe('EdgePropertyEditor delete and read-only', () => {
  it('deletes the relation and says so', () => {
    renderEditor(sensorsOfStation())

    fireEvent.click(screen.getByRole('button', { name: 'Delete relation' }))

    expect(deleteEdges).toHaveBeenCalledWith(['edge-1'])
    expect(toast.success).toHaveBeenCalledWith('Relation deleted')
  })

  it('disables every field and button in read-only mode', () => {
    isReadOnly = true
    renderEditor(sensorsOfStation())

    expect(screen.getByRole('combobox', { name: 'Relation type' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Swap direction' })).toBeDisabled()
    expect(screen.getByRole('combobox', { name: 'Cardinality' })).toBeDisabled()
    expect(screen.getByLabelText('Role')).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Delete relation' })).toBeDisabled()
  })
})

describe('EdgePropertyEditor for a new relation', () => {
  it('starts with the type select open on composition', () => {
    newEdgeId = 'edge-1'
    renderEditor(sensorsOfStation())

    // The open select hides the rest of the page from assistive technology.
    expect(screen.getByRole('combobox', { name: 'Relation type *', hidden: true })).toHaveAttribute(
      'aria-expanded',
      'true',
    )
    expect(screen.getByRole('option', { name: 'Composition' })).toHaveAttribute('data-state', 'checked')
  })

  it('forgets the new relation when the select closes', () => {
    newEdgeId = 'edge-1'
    renderEditor(sensorsOfStation())

    fireEvent.click(screen.getByRole('option', { name: 'Composition' }))

    expect(clearNewEdgeId).toHaveBeenCalled()
  })

  it('outlines the open type select in the primary color', () => {
    newEdgeId = 'edge-1'
    renderEditor(sensorsOfStation())

    expect(screen.getByRole('combobox', { name: 'Relation type *', hidden: true })).toHaveClass('border-primary')
    expect(screen.getByRole('listbox')).toHaveClass('border-primary')
  })

  it('keeps the select closed and not outlined for an existing relation', () => {
    newEdgeId = 'another-edge'
    renderEditor(sensorsOfStation())

    expect(screen.getByRole('combobox', { name: 'Relation type *' })).not.toHaveClass('border-primary')
    expect(screen.getByRole('combobox', { name: 'Relation type *' })).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('option')).not.toBeInTheDocument()
  })
})
