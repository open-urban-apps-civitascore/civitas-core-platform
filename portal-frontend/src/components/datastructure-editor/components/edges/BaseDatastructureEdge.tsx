'use client'

import { type EdgeProps, getBezierPath, Position } from '@xyflow/react'
import React from 'react'

import { RELATIONSHIP_STYLES, SELECTED_EDGE_COLOR } from '../../constants/edgeStyles'
import type { DatastructureEdge } from '../../types/diagram'
import type { RelationshipType } from '../../types/elements'

interface BaseDatastructureEdgeProps extends EdgeProps<DatastructureEdge> {
  relationshipType: RelationshipType
  markerEnd?: string
}

const END_LABEL_GAP = 8

// A label at an end of the edge starts beside the handle and runs away from the node, so the node does not cover it.
const endLabelPlacement = (x: number, position: Position): { x: number; textAnchor: 'start' | 'end' } =>
  position === Position.Left
    ? { x: x - END_LABEL_GAP, textAnchor: 'end' }
    : { x: x + END_LABEL_GAP, textAnchor: 'start' }

/**
 * Base component for all relationship edges
 * Provides common functionality for styling, labels, and path calculation
 */
export const BaseDatastructureEdge: React.FC<BaseDatastructureEdgeProps> = ({
  id,
  sourceX,
  sourceY,
  targetX,
  targetY,
  selected: isSelected,
  data,
  relationshipType,
  sourcePosition,
  targetPosition,
  markerEnd,
}) => {
  const [edgePath, labelX, labelY] = getBezierPath({
    sourceX,
    sourceY,
    sourcePosition,
    targetX,
    targetY,
    targetPosition,
    curvature: 0.25,
  })

  const style = RELATIONSHIP_STYLES[relationshipType]
  const relationship = data?.relationship

  const sourceLabel = endLabelPlacement(sourceX, sourcePosition)
  const targetLabel = endLabelPlacement(targetX, targetPosition)

  return (
    <>
      {/* Invisible wider path for easier selection */}
      <path
        id={`${id}-selector`}
        d={edgePath}
        fill="none"
        stroke="transparent"
        strokeWidth={20}
        className="react-flow__edge-interaction"
      />
      {/* Visible edge path */}
      <path
        id={id}
        style={{
          ...style,
          stroke: isSelected ? SELECTED_EDGE_COLOR : style.stroke,
          strokeWidth: isSelected ? 2 : style.strokeWidth,
        }}
        className="react-flow__edge-path"
        d={edgePath}
        markerEnd={markerEnd ? `url(#${markerEnd})` : undefined}
      />

      {/* Source multiplicity label */}
      {relationship?.sourceMultiplicity && (
        <text
          x={sourceLabel.x}
          y={sourceY - 6}
          className="react-flow__edge-text"
          style={{
            fontSize: '12px',
            fill: '#333333',
            textAnchor: sourceLabel.textAnchor,
            pointerEvents: 'none',
          }}
        >
          {relationship.sourceMultiplicity}
        </text>
      )}

      {/* Relationship name label (center) */}
      {relationship?.name && (
        <text
          x={labelX}
          y={labelY - 10}
          className="react-flow__edge-text"
          style={{
            fontSize: '12px',
            fill: '#333333',
            textAnchor: 'middle',
            pointerEvents: 'none',
            fontStyle: 'italic',
          }}
        >
          {relationship.name}
        </text>
      )}

      {/* Target multiplicity label */}
      {relationship?.targetMultiplicity && (
        <text
          x={targetLabel.x}
          y={targetY - 6}
          className="react-flow__edge-text"
          style={{
            fontSize: '12px',
            fill: '#333333',
            textAnchor: targetLabel.textAnchor,
            pointerEvents: 'none',
          }}
        >
          {relationship.targetMultiplicity}
        </text>
      )}

      {/* Source role label */}
      {relationship?.sourceRole && (
        <text
          x={sourceLabel.x}
          y={sourceY + 14}
          className="react-flow__edge-text"
          style={{
            fontSize: '11px',
            fill: '#666666',
            textAnchor: sourceLabel.textAnchor,
            pointerEvents: 'none',
          }}
        >
          {relationship.sourceRole}
        </text>
      )}

      {/* Target role label */}
      {relationship?.targetRole && (
        <text
          x={targetLabel.x}
          y={targetY + 14}
          className="react-flow__edge-text"
          style={{
            fontSize: '11px',
            fill: '#666666',
            textAnchor: targetLabel.textAnchor,
            pointerEvents: 'none',
          }}
        >
          {relationship.targetRole}
        </text>
      )}
    </>
  )
}
