'use client'

import { useReactFlow } from '@xyflow/react'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import { ReactNode, useCallback, useEffect, useRef, useState } from 'react'

import { cn } from '@/lib/utils'

interface SidePanelProps {
  side: 'left' | 'right'
  collapseLabel: string
  expandLabel: string
  /** Opens a collapsed panel each time it changes to a value, e.g. the id of a selected relation. */
  openRequestKey?: string | null
  isInitiallyCollapsed?: boolean
  className?: string
  children: ReactNode
}

// Collapsible frame beside the canvas. A toggle fits the view of the canvas again.
export const SidePanel = (props: SidePanelProps) => {
  const {
    side,
    collapseLabel,
    expandLabel,
    openRequestKey = null,
    isInitiallyCollapsed = false,
    className,
    children,
  } = props
  const { fitView } = useReactFlow()
  const [isCollapsed, setIsCollapsed] = useState(isInitiallyCollapsed)
  const CollapseIcon = side === 'left' ? ChevronLeft : ChevronRight
  const ExpandIcon = side === 'left' ? ChevronRight : ChevronLeft
  const borderClassName = side === 'left' ? 'border-r' : 'border-l'
  // The properties panel on the right is wider than the info panel on the left.
  const widthClassName = side === 'left' ? 'w-60' : 'w-96'

  const toggle = useCallback(
    (isNextCollapsed: boolean) => {
      setIsCollapsed(isNextCollapsed)
      requestAnimationFrame(() => {
        void fitView({ padding: 0.1 })
      })
    },
    [fitView],
  )

  const handledOpenRequestKey = useRef(openRequestKey)
  useEffect(() => {
    if (openRequestKey === handledOpenRequestKey.current) return
    handledOpenRequestKey.current = openRequestKey
    if (openRequestKey !== null && isCollapsed) toggle(false)
  }, [openRequestKey, isCollapsed, toggle])

  if (isCollapsed) {
    return (
      <div className={cn('w-12 border-gray-200 bg-white', borderClassName, className)}>
        <button
          type="button"
          onClick={() => toggle(false)}
          className="flex h-12 w-full items-center justify-center border-b border-gray-200 hover:bg-gray-50"
          aria-label={expandLabel}
        >
          <ExpandIcon size={16} />
        </button>
      </div>
    )
  }

  return (
    <div
      className={cn('relative overflow-y-auto border-gray-200 bg-white', widthClassName, borderClassName, className)}
    >
      <button
        type="button"
        onClick={() => toggle(true)}
        className="absolute right-2 top-2 rounded p-1 hover:bg-gray-100"
        aria-label={collapseLabel}
      >
        <CollapseIcon size={16} />
      </button>
      {children}
    </div>
  )
}
