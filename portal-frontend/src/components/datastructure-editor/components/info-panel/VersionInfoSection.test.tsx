import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { VersionInfoSection, type VersionInfoSectionProps } from './VersionInfoSection'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const propsOf = (overrides: Partial<VersionInfoSectionProps> = {}): VersionInfoSectionProps => ({
  version: '1.0.0',
  description: 'First',
  status: 'DRAFT',
  isInUse: false,
  isInUseByReleased: false,
  onDescriptionChange: vi.fn(),
  onStatusChange: vi.fn(),
  ...overrides,
})

describe('VersionInfoSection', () => {
  it('shows version, description with its counter and placeholder, and status', () => {
    render(<VersionInfoSection {...propsOf()} />)

    expect(screen.getByText('title')).toBeInTheDocument()
    expect(screen.getByText('1.0.0')).toBeInTheDocument()
    expect(screen.getByRole('textbox')).toHaveValue('First')
    expect(screen.getByRole('textbox')).toHaveAttribute('placeholder', 'descriptionPlaceholder')
    expect(screen.getByText('5/150')).toBeInTheDocument()
    expect(screen.getByTestId('statusDropdown')).toBeInTheDocument()
  })

  it('marks the description as required', () => {
    render(<VersionInfoSection {...propsOf()} />)

    expect(screen.getByLabelText('description*')).toBe(screen.getByRole('textbox'))
  })

  it.each([
    ['without a callback', { onDescriptionChange: undefined }],
    ['when read-only', { isDescriptionReadOnly: true }],
  ])('does not mark the description as required %s', (_case, overrides) => {
    render(<VersionInfoSection {...propsOf(overrides)} />)

    expect(screen.getByLabelText('description')).toBe(screen.getByRole('textbox'))
  })

  it('keeps a read-only description at a fixed height and lets an editable one grow', () => {
    const { rerender } = render(<VersionInfoSection {...propsOf({ isDescriptionReadOnly: true })} />)
    expect(screen.getByRole('textbox')).toHaveClass('field-sizing-fixed')

    rerender(<VersionInfoSection {...propsOf()} />)
    expect(screen.getByRole('textbox')).not.toHaveClass('field-sizing-fixed')
  })

  it('shows the error of the description below the field', () => {
    render(<VersionInfoSection {...propsOf({ description: '', descriptionError: 'Description is required' })} />)

    expect(screen.getByRole('textbox')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByRole('textbox')).toHaveAccessibleDescription('Description is required')
  })

  it('shows no error of the description without one', () => {
    render(<VersionInfoSection {...propsOf()} />)

    expect(screen.getByRole('textbox')).toHaveAttribute('aria-invalid', 'false')
    expect(screen.getByRole('textbox')).not.toHaveAccessibleDescription()
  })

  it('shows the origin only when it is given', () => {
    const { rerender } = render(<VersionInfoSection {...propsOf()} />)
    expect(screen.queryByTestId('versionOrigin')).not.toBeInTheDocument()

    rerender(<VersionInfoSection {...propsOf({ origin: 'Smart Data Models' })} />)
    expect(screen.getByText('origin')).toBeInTheDocument()
    expect(screen.getByTestId('versionOrigin')).toHaveTextContent('Smart Data Models')
  })

  it('shows the name of the data structure only when it is given', () => {
    const { rerender } = render(<VersionInfoSection {...propsOf()} />)
    expect(screen.queryByText('datastructure')).not.toBeInTheDocument()

    rerender(<VersionInfoSection {...propsOf({ datastructureName: 'Weather' })} />)
    expect(screen.getByText('datastructure')).toBeInTheDocument()
    expect(screen.getByText('Weather')).toBeInTheDocument()
  })

  it('shows "Draft" for a version without a number', () => {
    render(<VersionInfoSection {...propsOf({ version: null })} />)

    expect(screen.getByText('draft')).toBeInTheDocument()
  })

  it('reports a changed description and a chosen status', async () => {
    const props = propsOf({ canStage: true, canRelease: true })
    render(<VersionInfoSection {...props} />)

    fireEvent.change(screen.getByRole('textbox'), { target: { value: 'Changed' } })
    await userEvent.click(screen.getByTestId('statusDropdown'))
    await userEvent.click(await screen.findByTestId('statusOption-available'))

    expect(props.onDescriptionChange).toHaveBeenCalledWith('Changed')
    expect(props.onStatusChange).toHaveBeenCalledWith('AVAILABLE')
  })

  it('is read-only without callbacks', () => {
    render(<VersionInfoSection {...propsOf({ onDescriptionChange: undefined, onStatusChange: undefined })} />)

    expect(screen.getByRole('textbox')).toBeDisabled()
    expect(screen.queryByTestId('statusDropdown')).not.toBeInTheDocument()
    expect(screen.getByTestId('statusBadge')).toBeInTheDocument()
  })

  it('locks description and status when asked to', () => {
    render(<VersionInfoSection {...propsOf({ isDescriptionReadOnly: true, isStatusReadOnly: true })} />)

    expect(screen.getByRole('textbox')).toBeDisabled()
    expect(screen.queryByTestId('statusDropdown')).not.toBeInTheDocument()
  })

  it.each([
    [{ isInUse: true }, 'inUse'],
    [{ isInUse: true, isInUseByReleased: true }, 'inUseByReleased'],
    [{}, 'notInUse'],
  ])('names the usage of the version (%o)', (usage, label) => {
    render(<VersionInfoSection {...propsOf(usage)} />)

    expect(screen.getByRole('img', { name: label })).toBeInTheDocument()
  })
})
