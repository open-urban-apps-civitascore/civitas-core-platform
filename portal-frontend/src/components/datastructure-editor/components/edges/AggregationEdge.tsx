'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Aggregation Edge Component
 * Represents "has-a" relationships with weak ownership
 * Visual: Solid line with hollow diamond
 * UML Rule: Parent can exist independently of child
 */
export const AggregationEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="aggregation" markerEnd="aggregation" />
}
