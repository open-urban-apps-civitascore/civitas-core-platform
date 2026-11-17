'use client'

import type { EdgeProps } from '@xyflow/react'
import React from 'react'

import type { DatastructureEdge } from '../../types/diagram'
import { BaseDatastructureEdge } from './BaseDatastructureEdge'

/**
 * Association Edge Component
 * Represents basic associations between elements
 * Visual: Solid line with arrow
 * UML Rule: Most permissive - any element to any element
 */
export const AssociationEdge: React.FC<EdgeProps<DatastructureEdge>> = props => {
  return <BaseDatastructureEdge {...props} relationshipType="association" markerEnd="association" />
}
