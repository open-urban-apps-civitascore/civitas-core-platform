import { render, screen } from '@testing-library/react'
import { type EdgeProps, type Node, Position, ReactFlowProvider } from '@xyflow/react'
import { describe, expect, it } from 'vitest'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge, getSelfLoopPath } from './BaseDatastructureEdge'

const renderEdge = (sourcePosition: Position, targetPosition: Position, type = 'composition') =>
  render(
    <ReactFlowProvider>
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
                type,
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
      </svg>
    </ReactFlowProvider>,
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

  it('shows no cardinality or role on an inheritance', () => {
    renderEdge(Position.Right, Position.Left, 'inheritance')

    for (const label of ['0..*', 'parts', '1', 'whole']) expect(screen.queryByText(label)).not.toBeInTheDocument()
  })
})

describe('a relation of a class to itself', () => {
  it('runs as a loop out of both handles whose top lies above the top of the node', () => {
    const [path, labelX, labelY] = getSelfLoopPath(100, 100, Position.Left, 300, 100, Position.Right, 10)

    expect(path).toBe('M 100,100 C 40,-60 360,-60 300,100')
    expect(labelX).toBe(200)
    expect(labelY).toBe(-20)
  })

  it('is drawn above the node it belongs to', () => {
    // The top of the node lies 150 px above its handles.
    const nodes: Node[] = [{ id: 'a', position: { x: 100, y: -100 }, data: {} }]
    const { container } = render(
      <ReactFlowProvider initialNodes={nodes}>
        <svg>
          <BaseDatastructureEdge
            {...({
              id: 'e1',
              source: 'a',
              target: 'a',
              sourceX: 100,
              sourceY: 50,
              targetX: 300,
              targetY: 50,
              sourcePosition: Position.Left,
              targetPosition: Position.Right,
              data: { relationship: { id: 'r1', type: 'composition', source: 'a', target: 'a' } },
            } as unknown as EdgeProps<DatastructureEdge>)}
            relationshipType="composition"
          />
        </svg>
      </ReactFlowProvider>,
    )

    expect(container.querySelector('#e1')).toHaveAttribute('d', 'M 100,50 C 40,-190 360,-190 300,50')
  })
})
