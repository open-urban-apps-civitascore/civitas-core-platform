'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Realization Edge Component
 * Represents interface implementation relationships
 * Visual: Dashed line with hollow triangle arrow
 * UML Rule: class → interface only
 */
export const RealizationEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="realization" markerEnd="realization" />
}
