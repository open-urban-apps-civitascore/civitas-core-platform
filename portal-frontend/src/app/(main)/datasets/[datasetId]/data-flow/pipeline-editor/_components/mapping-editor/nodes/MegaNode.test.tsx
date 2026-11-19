import { render, screen } from '@testing-library/react'
import type { NodeProps } from '@xyflow/react'

import { MARKUP_NAME } from '@/test-support/markup'

import { field } from '../_types'
import { MegaNode, type MegaNodeData } from './MegaNode'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@xyflow/react', () => ({
  useUpdateNodeInternals: () => vi.fn(),
}))

vi.mock('@/components/node-editor', async importOriginal => ({
  ...(await importOriginal<typeof import('@/components/node-editor')>()),
  PortHandle: ({ id, portType, side, status }: { id: string; portType: string; side: string; status?: string }) => (
    <span
      data-testid="port-handle"
      data-field-id={id}
      data-port-type={portType}
      data-side={side}
      data-status={status}
    />
  ),
}))

const fields = [
  field('name', 'name', 'str', true),
  field('age', 'age', 'int', false),
  field('point', 'point', 'Point', false),
  field('address', 'address', 'object', false, [field('address.zip', 'zip', 'number', false)]),
]

const renderNode = (data: MegaNodeData) => render(<MegaNode {...({ id: 'node-1', data } as unknown as NodeProps)} />)

const hasHeaderText = (expected: string) => (_content: string, element: Element | null) =>
  element?.textContent === expected

describe('MegaNode', () => {
  it('renders a source node as the input side, with handles on the right', () => {
    renderNode({ role: 'source', schemaName: 'My Schema', fields })

    expect(screen.getByText(hasHeaderText('input · My Schema'))).toBeInTheDocument()
    const handles = screen.getAllByTestId('port-handle')
    expect(handles.length).toBe(5)
    handles.forEach(handle => expect(handle).toHaveAttribute('data-side', 'right'))
  })

  it('renders a target node as the output side, with handles on the left', () => {
    renderNode({ role: 'target', schemaName: 'Target Schema', fields })

    expect(screen.getByText(hasHeaderText('output · Target Schema'))).toBeInTheDocument()
    const handles = screen.getAllByTestId('port-handle')
    expect(handles.length).toBe(5)
    handles.forEach(handle => expect(handle).toHaveAttribute('data-side', 'left'))
  })

  it('marks required target leaves only', () => {
    const targetFields = [
      field('$.properties.reference', 'reference', 'str', true),
      field('$.name', 'name', 'str', true),
      field('$.optional', 'optional', 'str', false),
    ]
    renderNode({ role: 'target', schemaName: 'Datastream', fields: targetFields })

    expect(screen.getAllByLabelText('required')).toHaveLength(2)
    expect(screen.getAllByText('*')).toHaveLength(3) // two field markers and the legend marker
  })

  it('marks children of a connected required object but not the object row', () => {
    const targetFields = [
      field('$.unitOfMeasurement', 'unitOfMeasurement', 'object', true, [
        field('$.unitOfMeasurement.name', 'name', 'str', true),
      ]),
    ]
    renderNode({
      role: 'target',
      schemaName: 'Datastream',
      fields: targetFields,
      connectedTargetPaths: ['$.unitOfMeasurement.name'],
    })

    expect(screen.getAllByLabelText('required')).toHaveLength(1)
  })

  it('marks required children of creation containers when another field starts creation', () => {
    const targetFields = [
      field('$.name', 'name', 'str', true),
      field('$.Sensor', 'Sensor', 'object', false, [field('$.Sensor.name', 'sensorName', 'str', true)]),
      field('$.ObservedProperty', 'ObservedProperty', 'object', false, [
        field('$.ObservedProperty.name', 'propertyName', 'str', true),
      ]),
    ]
    renderNode({
      role: 'target',
      schemaName: 'Datastream',
      fields: targetFields,
      connectedTargetPaths: ['$.name'],
      activeRequiredContainers: ['$.Sensor', '$.ObservedProperty'],
    })

    expect(screen.getAllByLabelText('required')).toHaveLength(3)
  })

  it('hides the markers of create-only root fields while no create is mapped', () => {
    const targetFields = [
      field('$.properties.reference', 'reference', 'str', true),
      field('$.name', 'name', 'str', true),
      field('$.unitOfMeasurement', 'unitOfMeasurement', 'object', true, [
        field('$.unitOfMeasurement.symbol', 'symbol', 'str', true),
      ]),
    ]
    renderNode({
      role: 'target',
      schemaName: 'Datastream',
      fields: targetFields,
      connectedTargetPaths: ['$.properties.reference'],
      inactiveRequiredPaths: ['$.name', '$.unitOfMeasurement.symbol'],
    })

    // Only the reference keeps its marker: the other fields apply only to a create.
    expect(screen.getAllByLabelText('required')).toHaveLength(1)
  })

  it('shows requirements below an optional class only after a target field is connected', () => {
    const stream = field('$.Datastreams', 'Datastreams', 'array', false, [
      field('$.Datastreams[].name', 'name', 'str', true),
      field('$.Datastreams[].Sensor', 'Sensor', 'object', false, [
        field('$.Datastreams[].Sensor.name', 'sensorName', 'str', true),
      ]),
    ])
    const data: MegaNodeData = { role: 'target', schemaName: 'ThingTree', fields: [stream] }
    const view = renderNode(data)
    expect(screen.queryByLabelText('required')).not.toBeInTheDocument()

    view.rerender(
      <MegaNode
        {...({
          id: 'node-1',
          data: {
            ...data,
            connectedTargetPaths: ['$.Datastreams[].name'],
          },
        } as unknown as NodeProps)}
      />,
    )
    expect(screen.getAllByLabelText('required')).toHaveLength(1)

    view.rerender(
      <MegaNode
        {...({
          id: 'node-1',
          data: {
            ...data,
            connectedTargetPaths: ['$.Datastreams[].Sensor.name'],
          },
        } as unknown as NodeProps)}
      />,
    )
    expect(screen.getAllByLabelText('required')).toHaveLength(2)
  })

  it('appends the data structure version to the header when present', () => {
    renderNode({ role: 'source', schemaName: 'My Schema', version: '4.0.0', fields })

    expect(screen.getByText(hasHeaderText('input · My Schema · v4.0.0'))).toBeInTheDocument()
  })

  it('omits the version segment from the header for a draft (no version yet)', () => {
    renderNode({ role: 'source', schemaName: 'My Schema', version: null, fields })

    expect(screen.getByText(hasHeaderText('input · My Schema'))).toBeInTheDocument()
  })

  it('lists each row with its own field type, including nested fields', () => {
    renderNode({ role: 'source', schemaName: 'Schema', fields })

    expect(screen.getByText('str')).toBeInTheDocument()
    expect(screen.getByText('int')).toBeInTheDocument()
    expect(screen.getByText('Point')).toBeInTheDocument()
    expect(screen.getByText('object')).toBeInTheDocument()
    expect(screen.getByText('number')).toBeInTheDocument()
  })

  it('shows a field name with markup characters as text', () => {
    const data: MegaNodeData = {
      role: 'source',
      schemaName: 'Sensor',
      fields: [{ path: '$.field', name: MARKUP_NAME, type: 'str', portType: 'scalar' }],
    }

    const { container } = renderNode(data)

    expect(screen.getByText(MARKUP_NAME)).toBeInTheDocument()
    expect(container.querySelector('img')).toBeNull()
  })

  it('divides every entity from what precedes it, including one entity from the next', () => {
    const twoEntities = [
      field('name', 'name', 'str', true),
      field('address', 'address', 'object', false, [field('address.zip', 'zip', 'number', false)]),
      field('billing', 'billing', 'object', false, [field('billing.zip', 'zip', 'number', false)]),
    ]
    const { container } = renderNode({ role: 'source', schemaName: 'Schema', fields: twoEntities })

    // One divider before `address` (attribute -> entity) and one before `billing` (entity -> entity).
    expect(container.querySelectorAll('.border-t.border-border').length).toBe(2)
  })
})
