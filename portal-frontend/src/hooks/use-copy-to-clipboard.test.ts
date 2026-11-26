import { renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useCopyToClipboard } from './use-copy-to-clipboard'

vi.mock('sonner', () => ({
  toast: { success: vi.fn() },
}))

const mockWriteText = vi.fn()

describe('useCopyToClipboard', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: mockWriteText }, configurable: true })
  })

  it('writes the text to the clipboard and shows the success message', async () => {
    mockWriteText.mockResolvedValue(undefined)
    const { result } = renderHook(() => useCopyToClipboard())

    await result.current('https://example.org/context.jsonld', 'Copied')

    expect(mockWriteText).toHaveBeenCalledWith('https://example.org/context.jsonld')
    expect(toast.success).toHaveBeenCalledWith('Copied')
  })

  it('shows no message when the clipboard is not available', async () => {
    mockWriteText.mockRejectedValue(new Error('denied'))
    const { result } = renderHook(() => useCopyToClipboard())

    await result.current('text', 'Copied')

    expect(toast.success).not.toHaveBeenCalled()
  })
})
