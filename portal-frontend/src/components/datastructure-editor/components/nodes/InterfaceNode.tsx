'use client'

import type { NodeProps } from '@xyflow/react'

import type { DatastructureNodeData } from '../../types/diagram'
import type { AttributeType, InterfaceElement, Parameter } from '../../types/elements'
import { BaseDatastructureNode, NodeLine, NodeSection } from './BaseDatastructureNode'

// Helper to format attribute type names
const formatTypeName = (type: AttributeType): string => {
  if (typeof type === 'string') {
    return type
  }
  return type.name
}

// Helper to format parameter list
const formatParameters = (parameters: Parameter[]): string => {
  if (!parameters || parameters.length === 0) return ''
  return parameters.map(param => `${param.name}: ${formatTypeName(param.type)}`).join(', ')
}

export const InterfaceNode: React.FC<NodeProps> = ({ data, selected: isSelected = false }) => {
  const nodeData = data as DatastructureNodeData
  const element = nodeData.element as InterfaceElement

  return (
    <BaseDatastructureNode
      elementType="interface"
      isSelected={isSelected}
      stereotype={element.stereotype || '<<interface>>'}
      name={element.name}
      isRoot={element.isRoot}
    >
      {/* Operations Section - Interfaces only have operations */}
      <NodeSection isEmpty={!element.operations || element.operations.length === 0}>
        {element.operations?.map(operation => (
          <NodeLine key={operation.id} isAbstract={true}>
            {operation.name}({formatParameters(operation.parameters)})
            {operation.returnType && `: ${formatTypeName(operation.returnType)}`}
            {operation.isStatic && ' {static}'}
          </NodeLine>
        ))}
      </NodeSection>
    </BaseDatastructureNode>
  )
}
