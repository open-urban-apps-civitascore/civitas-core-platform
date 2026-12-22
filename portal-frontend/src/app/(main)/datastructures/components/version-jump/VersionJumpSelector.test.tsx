import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { VersionJumpSelector } from './VersionJumpSelector'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const onChange = vi.fn()

const defaultProps = {
  value: 'MINOR' as const,
  onChange,
  nextMajorVersion: '3.0.0',
  nextMinorVersion: '1.2.0',
  hint: 'Test hint',
}

const majorRadio = () => screen.getByRole('radio', { name: /^major/ })

describe('VersionJumpSelector', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows both increments with their next number, their descriptions and the hint', () => {
    render(<VersionJumpSelector {...defaultProps} />)

    expect(screen.getByRole('radiogroup', { name: 'versionJump' })).toBeInTheDocument()
    expect(majorRadio().closest('label')).toHaveTextContent('major3.0.0majorDescription')
    expect(screen.getByRole('radio', { name: /^minor/ }).closest('label')).toHaveTextContent(
      'minor1.2.0minorDescription',
    )
    expect(screen.getByText('Test hint')).toBeInTheDocument()
  })

  it('shows no hint without one', () => {
    render(<VersionJumpSelector {...defaultProps} hint={undefined} />)

    expect(screen.queryByText('Test hint')).not.toBeInTheDocument()
  })

  it('selects the given value', () => {
    render(<VersionJumpSelector {...defaultProps} />)

    expect(screen.getByRole('radio', { name: /^minor/ })).toBeChecked()
    expect(majorRadio()).not.toBeChecked()
  })

  it('calls onChange with the clicked increment', async () => {
    render(<VersionJumpSelector {...defaultProps} />)

    await userEvent.click(majorRadio())

    expect(onChange).toHaveBeenCalledWith('MAJOR')
  })

  it('locks both increments when disabled', () => {
    render(<VersionJumpSelector {...defaultProps} isDisabled />)

    expect(majorRadio()).toBeDisabled()
    expect(screen.getByRole('radio', { name: /^minor/ })).toBeDisabled()
  })
})
