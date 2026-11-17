'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Dependency Edge Component
 * Represents "uses" relationships (temporary dependencies)
 * Visual: Dashed line with arrow
 * UML Rule: One element uses another temporarily
 */
export const DependencyEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="dependency" markerEnd="dependency" />
}
