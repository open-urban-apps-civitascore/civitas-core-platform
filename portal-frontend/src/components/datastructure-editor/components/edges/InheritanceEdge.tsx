'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Inheritance Edge Component
 * Represents generalization relationships between classes
 * Visual: Solid line with hollow triangle arrow
 * UML Rule: class → class/abstractClass only
 */
export const InheritanceEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="inheritance" markerEnd="inheritance" />
}
