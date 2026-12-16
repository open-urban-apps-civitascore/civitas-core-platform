import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

import { InspectorHeader } from './InspectorHeader'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

describe('InspectorHeader', () => {
  it('shows the node type below a custom label', () => {
    render(<InspectorHeader nodeType="mapping" label="Sensor to Observation" isConfigured />)

    expect(screen.getByText('Sensor to Observation')).toBeInTheDocument()
    expect(screen.getByText('nodeTypes.mapping')).toBeInTheDocument()
  })

  it('shows the node type only once when the label is the node type', () => {
    render(<InspectorHeader nodeType="mapping" label="nodeTypes.mapping" isConfigured />)

    expect(screen.getAllByText('nodeTypes.mapping')).toHaveLength(1)
  })

  it('shows the description below the label', () => {
    render(<InspectorHeader nodeType="frost" label="Test Storage 1" description="Holds sensor data" isConfigured />)
    expect(screen.getByText('Holds sensor data')).toBeInTheDocument()
  })

  it('offers to edit the Data storage in its menu', async () => {
    const onEditDataStorage = vi.fn()
    render(
      <InspectorHeader nodeType="frost" label="Test Storage 1" isConfigured onEditDataStorage={onEditDataStorage} />,
    )
    await userEvent.click(screen.getByRole('button', { name: 'menuLabel' }))
    await userEvent.click(screen.getByRole('menuitem', { name: 'edit' }))

    expect(onEditDataStorage).toHaveBeenCalledTimes(1)
  })

  it('shows no menu without an edit action', () => {
    render(<InspectorHeader nodeType="frost" label="Test Storage 1" isConfigured />)
    expect(screen.queryByRole('button', { name: 'menuLabel' })).not.toBeInTheDocument()
  })

  it('shows the configuration status when it is given', () => {
    render(<InspectorHeader nodeType="mapping" label="Sensor to Observation" isConfigured={false} />)
    expect(screen.getByText('notConfigured')).toBeInTheDocument()
  })

  it('shows no configuration status without one, as for a sink node', () => {
    render(<InspectorHeader nodeType="frost" label="Test Storage 1" />)
    expect(screen.queryByText('configured')).not.toBeInTheDocument()
    expect(screen.queryByText('notConfigured')).not.toBeInTheDocument()
  })
})
