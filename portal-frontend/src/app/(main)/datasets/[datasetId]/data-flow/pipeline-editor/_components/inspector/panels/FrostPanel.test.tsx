import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

import type { FrostNodeData } from '../../../_types/nodes'
import { FrostPanel } from './FrostPanel'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const portStructure = vi.fn()
vi.mock('@/app/services/api/published-structures/clientRequests', () => ({
  useGetPublishedStructure: (options: { structureKey?: string }) => portStructure(options),
}))

beforeEach(() => {
  portStructure.mockReturnValue({ data: undefined })
})

/** The structure a port publishes, in the shape the generator writes. */
const observationsModel = {
  title: 'Observations',
  type: 'object',
  properties: { observation: { $ref: '#/$defs/Observation' } },
  $defs: {
    Observation: {
      type: 'object',
      title: 'Observation',
      properties: {
        result: {},
        resultTime: { type: 'string', format: 'date-time' },
        parameters: { $ref: '#/$defs/ObservationParameters' },
      },
      required: ['result', 'parameters'],
    },
    ObservationParameters: {
      type: 'object',
      title: 'ObservationParameters',
      properties: {
        reference: { type: 'string', 'x-core-primaryKey': true },
        thingReference: { type: 'string' },
      },
      required: ['thingReference'],
    },
  },
}

const datastreamModel = {
  title: 'Datastream',
  type: 'object',
  properties: { datastream: { $ref: '#/$defs/Datastream' } },
  $defs: {
    Datastream: {
      type: 'object',
      properties: { name: { type: 'string' }, properties: { $ref: '#/$defs/DatastreamProperties' } },
      required: ['name', 'properties'],
    },
    DatastreamProperties: {
      type: 'object',
      properties: {
        reference: { type: 'string', 'x-core-primaryKey': true },
        thingReference: { type: 'string' },
      },
      required: ['reference', 'thingReference'],
    },
  },
}

// The select is a Radix listbox, and jsdom implements neither pointer capture nor scrollIntoView.
// Without these the list never opens and every interaction test fails for the environment rather
// than for the component. Kept local: this is the first Radix select under test here.
beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.setPointerCapture = vi.fn()
  Element.prototype.releasePointerCapture = vi.fn()
  Element.prototype.scrollIntoView = vi.fn()
})

const nodeData: FrostNodeData = {
  label: 'Sensor Data Storage',
  configured: false,
  entityType: 'frost',
  version: '1.1',
}

const renderPanel = (overrides: Partial<FrostNodeData> = {}, onUpdate = vi.fn()) => {
  render(<FrostPanel data={{ ...nodeData, ...overrides }} onUpdate={onUpdate} isLocked={false} />)
  return onUpdate
}

describe('FrostPanel', () => {
  it('offers no port on a new node', () => {
    renderPanel()

    // An empty port is an error state, not an empty field: the platform must not pick the logic.
    expect(screen.getByRole('combobox')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('frostPanel.portPlaceholder')).toBeInTheDocument()
  })

  it('marks the port as required', () => {
    renderPanel()

    expect(screen.getByRole('combobox')).toHaveAttribute('aria-required', 'true')
    expect(screen.getByText('*')).toBeInTheDocument()
  })

  it('lists the ports grouped by logic class', async () => {
    renderPanel()

    await userEvent.click(screen.getByRole('combobox'))

    expect(screen.getByText('frostPanel.logic.ownKey')).toBeInTheDocument()
    expect(screen.getByText('frostPanel.logic.parentReference')).toBeInTheDocument()
    expect(screen.getByText('frostPanel.logic.composite')).toBeInTheDocument()
    expect(screen.getByRole('option', { name: /Things/ })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: /ThingTree/ })).toBeInTheDocument()
  })

  it('shows what each port costs for each record', async () => {
    renderPanel()

    await userEvent.click(screen.getByRole('combobox'))

    // The cost is what lets the modeller choose without knowing the implementation.
    expect(screen.getByText('frostPanel.ports.ThingTree.cost')).toBeInTheDocument()
  })

  it('marks the node configured when a port is selected', async () => {
    const onUpdate = renderPanel()

    await userEvent.click(screen.getByRole('combobox'))
    await userEvent.click(screen.getByRole('option', { name: /Observations/ }))

    expect(onUpdate).toHaveBeenCalledWith({ port: 'Observations', configured: true })
  })

  it('shows the structure the selected port publishes', () => {
    portStructure.mockReturnValue({ data: { data: observationsModel } })
    renderPanel({ port: 'Observations', configured: true })

    expect(screen.getByText('frostPanel.ports.Observations.description')).toBeInTheDocument()
    expect(screen.getByText('result')).toBeInTheDocument()
    expect(screen.getByText('thingReference')).toBeInTheDocument()
    // The data type of a field.
    expect(screen.getByText('datetime')).toBeInTheDocument()
    expect(screen.getByText('reference')).toBeInTheDocument()
    // The optional Observation reference and required Thing reference are lookup keys.
    const structureTree = screen.getAllByRole('list')[0]
    expect(within(structureTree).getAllByText('*')).toHaveLength(5)
    expect(within(structureTree).getAllByTitle('lookup')).toHaveLength(2)
    expect(within(structureTree).getAllByTitle('required')).toHaveLength(3)
  })

  it('shows both lookup and required markers for Datastream reference keys', () => {
    portStructure.mockReturnValue({ data: { data: datastreamModel } })
    renderPanel({ port: 'Datastream', configured: true })

    const structureTree = screen.getAllByRole('list')[0]
    expect(within(structureTree).getAllByTitle('lookup')).toHaveLength(2)
    expect(within(structureTree).getAllByTitle('required')).toHaveLength(3)
  })

  it('marks Datastream create fields as required only to create', () => {
    portStructure.mockReturnValue({ data: { data: datastreamModel } })
    renderPanel({ port: 'Datastream', configured: true })

    // A record that refers to an existing Datastream does not need its name.
    const structureTree = screen.getAllByRole('list')[0]
    const nameRow = within(structureTree).getByText('name').parentElement as HTMLElement
    expect(within(nameRow).getByTitle('requiredToCreate')).toBeInTheDocument()
    expect(within(nameRow).queryByTitle('required')).not.toBeInTheDocument()
  })

  it('names the references while the structure is not there', () => {
    // A failed or pending request must not leave the panel empty: what the port resolves is known
    // here, and a modeller who reads it can start.
    renderPanel({ port: 'Observations', configured: true })

    expect(screen.getByText('frostPanel.expects')).toBeInTheDocument()
    expect(screen.getByText('frostPanel.ports.Observations.expects')).toBeInTheDocument()
  })

  it('shows no port summary while no port is selected', () => {
    renderPanel()

    expect(screen.queryByText('frostPanel.expects')).not.toBeInTheDocument()
  })

  it('shows the internal server and the version', () => {
    renderPanel()

    const valueOf = (label: string) => screen.getByText(label).nextElementSibling
    expect(screen.queryByText('frostPanel.serverName')).not.toBeInTheDocument()
    expect(valueOf('frostPanel.serverUrl')).toHaveTextContent('frostPanel.internalServer')
    expect(valueOf('frostPanel.version')).toHaveTextContent('1.1')
  })

  it.each([
    [false, 'notConfigured'],
    [true, 'configured'],
  ])('shows the configuration status next to the selection (configured: %s)', (configured, text) => {
    renderPanel({ configured })
    expect(screen.getByText(text)).toBeInTheDocument()
  })
})
