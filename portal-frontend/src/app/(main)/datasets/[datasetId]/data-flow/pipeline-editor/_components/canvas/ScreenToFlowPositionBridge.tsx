'use client'

import { useReactFlow } from '@xyflow/react'
import { useEffect } from 'react'

import { useActivePipeline } from '../../_hooks/use-active-pipeline'

export const ScreenToFlowPositionBridge = () => {
  const { screenToFlowPosition } = useReactFlow()
  const { registerScreenToFlowPosition } = useActivePipeline()

  useEffect(() => {
    registerScreenToFlowPosition(screenToFlowPosition)
    return () => registerScreenToFlowPosition(null)
  }, [screenToFlowPosition, registerScreenToFlowPosition])

  return null
}
