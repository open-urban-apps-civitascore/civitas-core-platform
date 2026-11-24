'use client'

import { JSX } from 'react'

import type { DiagramSession } from '../../types/session'
import { DatastructureCanvas } from '../canvas/DatastructureCanvas'

interface TabContentProps {
  session: DiagramSession
  isActive: boolean
  placeHolder?: JSX.Element
  hasBottomBar?: boolean
  hasEmptyState?: boolean
}

export const TabContent: React.FC<TabContentProps> = props => {
  const { isActive, placeHolder, hasBottomBar, hasEmptyState } = props
  if (!isActive) {
    return null // Don't render inactive tabs to improve performance
  }

  return (
    <div className="flex-1 h-full">
      <DatastructureCanvas
        className="flex-1"
        placeHolder={placeHolder}
        hasBottomBar={hasBottomBar}
        hasEmptyState={hasEmptyState}
      />
    </div>
  )
}
