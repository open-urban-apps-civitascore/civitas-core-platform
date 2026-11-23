'use client'

import { useSortable } from '@dnd-kit/react/sortable'
import { GripVertical } from 'lucide-react'
import type { ReactNode } from 'react'

import { TableBody } from '@/components/ui/table'

interface SortableAttributeBodyProps {
  id: string
  index: number
  handleLabel: string
  // Renders the rows of the attribute, with the handle in their first cell.
  children: (handle: ReactNode) => ReactNode
}

export const SortableAttributeBody = (props: SortableAttributeBodyProps) => {
  const { id, index, handleLabel, children } = props
  const { ref, handleRef } = useSortable({ id, index })
  const handle = (
    <button
      type="button"
      ref={handleRef}
      className="flex h-8 w-4 cursor-grab items-center justify-center rounded text-muted-foreground hover:bg-muted"
      aria-label={handleLabel}
    >
      <GripVertical className="size-3.5" />
    </button>
  )
  return <TableBody ref={ref}>{children(handle)}</TableBody>
}
