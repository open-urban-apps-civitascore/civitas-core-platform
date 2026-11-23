import { render, screen } from '@testing-library/react'
import { type EdgeProps, Position } from '@xyflow/react'
import { describe, expect, it } from 'vitest'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

const renderEdge = (sourcePosition: Position, targetPosition: Position) =>
  render(
    <svg>
      <BaseDatastructureEdge
        {...({
          id: 'e1',
          source: 'a',
          target: 'b',
          sourceX: 100,
          sourceY: 50,
          targetX: 300,
          targetY: 50,
          sourcePosition,
          targetPosition,
          data: {
            relationship: {
              id: 'r1',
              type: 'composition',
              source: 'a',
              target: 'b',
              sourceMultiplicity: '0..*',
              targetMultiplicity: '1',
              sourceRole: 'parts',
              targetRole: 'whole',
            },
          },
        } as unknown as EdgeProps<DatastructureEdge>)}
        relationshipType="composition"
      />
    </svg>,
  )

const placementOf = (text: string) => {
  const label = screen.getByText(text)
  return { x: Number(label.getAttribute('x')), textAnchor: label.style.textAnchor }
}

describe('BaseDatastructureEdge', () => {
  it('places the labels at both ends beside the handles, away from the nodes', () => {
    renderEdge(Position.Right, Position.Left)

    expect(placementOf('0..*')).toEqual({ x: 108, textAnchor: 'start' })
    expect(placementOf('parts')).toEqual({ x: 108, textAnchor: 'start' })
    expect(placementOf('1')).toEqual({ x: 292, textAnchor: 'end' })
    expect(placementOf('whole')).toEqual({ x: 292, textAnchor: 'end' })
  })

  it('places the labels away from the nodes when the edge runs from a left to a right handle', () => {
    renderEdge(Position.Left, Position.Right)

    expect(placementOf('0..*')).toEqual({ x: 92, textAnchor: 'end' })
    expect(placementOf('1')).toEqual({ x: 308, textAnchor: 'start' })
  })
})
