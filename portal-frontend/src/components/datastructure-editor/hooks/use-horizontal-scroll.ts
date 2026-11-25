import { RefObject, useCallback, useEffect, useState } from 'react'

// contentKey: changes whenever the children change, because adding a child does not resize the element.
export const useHorizontalScroll = (ref: RefObject<HTMLElement | null>, contentKey: unknown) => {
  const [canScrollLeft, setCanScrollLeft] = useState(false)
  const [canScrollRight, setCanScrollRight] = useState(false)

  const update = useCallback(() => {
    const element = ref.current
    if (!element) return
    setCanScrollLeft(element.scrollLeft > 0)
    setCanScrollRight(element.scrollLeft + element.clientWidth < element.scrollWidth - 1)
  }, [ref])

  useEffect(() => {
    const element = ref.current
    if (!element) return
    update()
    const observer = new ResizeObserver(update)
    observer.observe(element)
    element.addEventListener('scroll', update)
    return () => {
      observer.disconnect()
      element.removeEventListener('scroll', update)
    }
  }, [ref, update, contentKey])

  const scrollByPage = useCallback(
    (direction: 'left' | 'right') => {
      const element = ref.current
      if (!element) return
      const distance = element.clientWidth * 0.8
      element.scrollBy({ left: direction === 'left' ? -distance : distance, behavior: 'smooth' })
    },
    [ref],
  )

  return { canScrollLeft, canScrollRight, scrollByPage }
}
