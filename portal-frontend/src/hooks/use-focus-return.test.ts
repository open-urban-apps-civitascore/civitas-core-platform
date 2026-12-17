import { renderHook } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { useFocusReturn } from './use-focus-return'

describe('useFocusReturn', () => {
  it('gives the focus to the element of the ref instead of the default target', () => {
    const { result } = renderHook(() => useFocusReturn())
    const button = document.createElement('button')
    document.body.append(button)
    result.current.returnFocusRef.current = button
    const event = new Event('focusout', { cancelable: true })

    result.current.handleCloseAutoFocus(event)

    expect(event.defaultPrevented).toBe(true)
    expect(button).toHaveFocus()
    button.remove()
  })

  it('keeps the default target from taking the focus while the ref is empty', () => {
    const { result } = renderHook(() => useFocusReturn())
    const event = new Event('focusout', { cancelable: true })

    result.current.handleCloseAutoFocus(event)

    expect(event.defaultPrevented).toBe(true)
  })
})
