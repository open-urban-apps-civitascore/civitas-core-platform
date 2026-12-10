import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { VersionSelectionModal } from './VersionSelectionModal'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const onCancel = vi.fn()
const onConfirm = vi.fn()

const defaultProps = {
  isOpen: true,
  title: 'Start empty',
  nextMajorVersion: '3.0.0',
  nextMinorVersion: '2.1.0',
  onCancel,
  onConfirm,
}

const majorRadio = () => screen.getByRole('radio', { name: /^major/ })
const minorRadio = () => screen.getByRole('radio', { name: /^minor/ })

describe('VersionSelectionModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows the title, the close button, both increments with their next number and the hints', () => {
    render(<VersionSelectionModal {...defaultProps} />)

    expect(screen.getByRole('heading', { name: 'Start empty' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Close' })).toBeInTheDocument()
    expect(screen.getByRole('radiogroup', { name: 'versionJump' })).toBeInTheDocument()
    expect(majorRadio().closest('label')).toHaveTextContent('major3.0.0majorDescription')
    expect(minorRadio().closest('label')).toHaveTextContent('minor2.1.0minorDescription')
    expect(screen.getByText('expectedNumberHint')).toBeInTheDocument()
    expect(screen.getByText('draftHint')).toBeInTheDocument()
  })

  it('shows the increasing part of each number in bold', () => {
    render(<VersionSelectionModal {...defaultProps} />)

    expect(screen.getByText('3')).toHaveClass('font-bold')
    expect(screen.getByText('1')).toHaveClass('font-bold')
  })

  it('selects minor at the start', () => {
    render(<VersionSelectionModal {...defaultProps} />)

    expect(minorRadio()).toBeChecked()
    expect(majorRadio()).not.toBeChecked()
  })

  it('confirms minor without a change', async () => {
    render(<VersionSelectionModal {...defaultProps} />)

    await userEvent.click(screen.getByTestId('confirmButton'))

    expect(onConfirm).toHaveBeenCalledWith('MINOR')
  })

  it('confirms major after a click on major', async () => {
    render(<VersionSelectionModal {...defaultProps} />)

    await userEvent.click(majorRadio())
    await userEvent.click(screen.getByTestId('confirmButton'))

    expect(onConfirm).toHaveBeenCalledWith('MAJOR')
  })

  it.each([
    { action: 'cancel', button: () => screen.getByTestId('discardButton') },
    { action: 'the close button', button: () => screen.getByRole('button', { name: 'Close' }) },
  ])('cancels without a confirmation on $action', async ({ button }) => {
    render(<VersionSelectionModal {...defaultProps} />)

    await userEvent.click(button())

    expect(onCancel).toHaveBeenCalledTimes(1)
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('keeps major selected until the modal is closed', async () => {
    render(<VersionSelectionModal {...defaultProps} />)

    await userEvent.click(majorRadio())
    await userEvent.click(screen.getByTestId('confirmButton'))

    expect(majorRadio()).toBeChecked()
  })

  it.each([
    { action: 'a cancel', buttonTestId: 'discardButton' },
    { action: '"Create version"', buttonTestId: 'confirmButton' },
  ])('selects minor again when it opens after $action', async ({ buttonTestId }) => {
    const { rerender } = render(<VersionSelectionModal {...defaultProps} />)
    await userEvent.click(majorRadio())
    await userEvent.click(screen.getByTestId(buttonTestId))

    rerender(<VersionSelectionModal {...defaultProps} isOpen={false} />)
    rerender(<VersionSelectionModal {...defaultProps} />)

    expect(minorRadio()).toBeChecked()
  })
})
