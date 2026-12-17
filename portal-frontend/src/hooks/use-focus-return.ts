import { useCallback, useRef } from 'react'

/** A ref for the element that gets the focus when a dialog closes, and the dialog's `onCloseAutoFocus`. */
export const useFocusReturn = <T extends HTMLElement = HTMLButtonElement>() => {
  const returnFocusRef = useRef<T>(null)

  const handleCloseAutoFocus = useCallback((event: Event) => {
    event.preventDefault()
    returnFocusRef.current?.focus()
  }, [])

  return { returnFocusRef, handleCloseAutoFocus }
}
