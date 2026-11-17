'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Composition Edge Component
 * Represents "part-of" relationships with strong ownership
 * Visual: Solid line with filled diamond
 * UML Rule: Child cannot exist without parent (strong ownership)
 */
export const CompositionEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="composition" markerEnd="composition" />
}
