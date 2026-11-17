'use client'

import type { NodeProps } from '@xyflow/react'

import type { DatastructureNodeData } from '../../types/diagram'
import type { EnumerationElement } from '../../types/elements'
import { BaseDatastructureNode, NodeLine, NodeSection } from './BaseDatastructureNode'

export const EnumNode: React.FC<NodeProps> = ({ data, selected: isSelected = false }) => {
  const nodeData = data as DatastructureNodeData
  const element = nodeData.element as EnumerationElement

  return (
    <BaseDatastructureNode
      elementType="enumeration"
      isSelected={isSelected}
      stereotype={element.stereotype || '<<enumeration>>'}
      name={element.name}
    >
      {/* Literals Section - Enumerations have literal values */}
      <NodeSection isEmpty={!element.literals || element.literals.length === 0}>
        {element.literals?.map(literal => (
          <NodeLine key={literal.id}>
            {literal.name}
            {literal.value !== undefined && ` = ${literal.value}`}
          </NodeLine>
        ))}
      </NodeSection>
    </BaseDatastructureNode>
  )
}
