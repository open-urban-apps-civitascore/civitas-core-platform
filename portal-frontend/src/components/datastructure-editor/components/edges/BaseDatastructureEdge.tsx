'use client'

import { type EdgeProps, getBezierPath, Position, useInternalNode } from '@xyflow/react'
import React from 'react'

import { RELATIONSHIP_STYLES, SELECTED_EDGE_COLOR } from '../../constants/edgeStyles'
import { classifyStructuralEdge } from '../../services/containment'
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

const SELF_LOOP_REACH = 60
const SELF_LOOP_CLEARANCE = 30

const outwardOf = (position: Position): number => {
  if (position === Position.Left) return -1
  if (position === Position.Right) return 1
  return 0
}

// A loop from one handle to the other whose top lies a fixed distance above the top of the node.
export const getSelfLoopPath = (
  sourceX: number,
  sourceY: number,
  sourcePosition: Position,
  targetX: number,
  targetY: number,
  targetPosition: Position,
  nodeTopY: number,
): [path: string, labelX: number, labelY: number] => {
  const sourceControlX = sourceX + outwardOf(sourcePosition) * SELF_LOOP_REACH
  const targetControlX = targetX + outwardOf(targetPosition) * SELF_LOOP_REACH
  const labelY = nodeTopY - SELF_LOOP_CLEARANCE
  // The middle of a cubic curve with two equal control heights c lies at (sourceY + 6c + targetY) / 8.
  const controlY = (8 * labelY - sourceY - targetY) / 6
  const path = `M ${sourceX},${sourceY} C ${sourceControlX},${controlY} ${targetControlX},${controlY} ${targetX},${targetY}`
  const labelX = (sourceX + 3 * sourceControlX + 3 * targetControlX + targetX) / 8
  return [path, labelX, labelY]
}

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
  source,
  target,
}) => {
  const sourceNode = useInternalNode(source)
  const [edgePath, labelX, labelY] =
    source === target
      ? getSelfLoopPath(
          sourceX,
          sourceY,
          sourcePosition,
          targetX,
          targetY,
          targetPosition,
          sourceNode?.internals.positionAbsolute.y ?? Math.min(sourceY, targetY),
        )
      : getBezierPath({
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
  // Only a part has a cardinality and a role.
  const hasEndLabels = !!relationship && classifyStructuralEdge(relationship) !== null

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
      {hasEndLabels && relationship?.sourceMultiplicity && (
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
      {hasEndLabels && relationship?.targetMultiplicity && (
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
      {hasEndLabels && relationship?.sourceRole && (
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
      {hasEndLabels && relationship?.targetRole && (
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
