import { render } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { ScreenToFlowPositionBridge } from './ScreenToFlowPositionBridge'

const { mockScreenToFlowPosition, mockRegister } = vi.hoisted(() => ({
  mockScreenToFlowPosition: vi.fn(),
  mockRegister: vi.fn(),
}))

vi.mock('@xyflow/react', () => ({
  useReactFlow: () => ({ screenToFlowPosition: mockScreenToFlowPosition }),
}))

vi.mock('../../_hooks/use-active-pipeline', () => ({
  useActivePipeline: () => ({ registerScreenToFlowPosition: mockRegister }),
}))

describe('ScreenToFlowPositionBridge', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('registers screenToFlowPosition from useReactFlow', () => {
    render(<ScreenToFlowPositionBridge />)
    expect(mockRegister).toHaveBeenCalledWith(mockScreenToFlowPosition)
  })

  it('removes the conversion when the canvas goes away', () => {
    const { unmount } = render(<ScreenToFlowPositionBridge />)
    unmount()
    expect(mockRegister).toHaveBeenLastCalledWith(null)
  })
})
