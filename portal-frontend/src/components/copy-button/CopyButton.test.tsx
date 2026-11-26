import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { CopyButton } from './CopyButton'

vi.mock('sonner', () => ({
  toast: { success: vi.fn() },
}))

const mockWriteText = vi.fn().mockResolvedValue(undefined)

describe('CopyButton', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: mockWriteText }, configurable: true })
  })

  it('copies the text and shows the success message on click', async () => {
    render(<CopyButton text="https://example.org/a" successMessage="Copied" ariaLabel="Copy URL" />)

    await userEvent.click(screen.getByRole('button', { name: 'Copy URL' }))

    expect(mockWriteText).toHaveBeenCalledWith('https://example.org/a')
    expect(toast.success).toHaveBeenCalledWith('Copied')
  })

  it('copies the result of a text function', async () => {
    render(<CopyButton text={() => 'computed'} successMessage="Copied" ariaLabel="Copy" />)

    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))

    expect(mockWriteText).toHaveBeenCalledWith('computed')
  })

  it('calls onClick before it copies', async () => {
    const onClick = vi.fn()
    render(<CopyButton text="x" successMessage="Copied" ariaLabel="Copy" onClick={onClick} />)

    await userEvent.click(screen.getByRole('button', { name: 'Copy' }))

    expect(onClick).toHaveBeenCalledTimes(1)
    expect(onClick.mock.invocationCallOrder[0]).toBeLessThan(mockWriteText.mock.invocationCallOrder[0])
  })
})
