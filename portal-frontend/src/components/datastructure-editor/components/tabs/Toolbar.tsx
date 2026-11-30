'use client'

import { ReactNode } from 'react'

interface ToolbarProps {
  children: ReactNode
}

export const Toolbar: React.FC<ToolbarProps> = props => {
  const { children } = props

  return (
    <div className="flex h-12 shrink-0 items-center gap-2 px-3 bg-white border-b border-gray-200" data-testid="toolbar">
      <div className="flex-1" />
      {children}
    </div>
  )
}
