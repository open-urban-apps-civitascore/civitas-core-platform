'use client'

import type { NodeProps } from '@xyflow/react'
import { useTranslations } from 'next-intl'

import { anyOfTypesOf, formatAttributeType } from '../../constants/attributeTypes'
import type { DatastructureNodeData } from '../../types/diagram'
import type { AbstractClassElement, AttributeType, Parameter } from '../../types/elements'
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

export const AbstractClassNode: React.FC<NodeProps> = ({ data, selected: isSelected = false }) => {
  const tTypes = useTranslations('datastructureEditor.attributeTypes')
  const nodeData = data as DatastructureNodeData
  const element = nodeData.element as AbstractClassElement

  return (
    <BaseDatastructureNode
      elementType="abstractClass"
      isSelected={isSelected}
      stereotype={element.stereotype}
      name={element.name}
      isRoot={element.isRoot}
      hasBranch={nodeData.hasBranch}
      hiddenBranchCount={nodeData.hiddenBranchCount}
      hidingBranchIds={nodeData.hidingBranchIds}
    >
      {/* Attributes Section */}
      <NodeSection isEmpty={!element.attributes || element.attributes.length === 0}>
        {element.attributes?.map(attribute => (
          <NodeLine key={attribute.id}>
            {attribute.name}: {anyOfTypesOf(attribute) ? tTypes('multipleTypes') : formatAttributeType(attribute)}
            {attribute.isId && ' {id}'}
            {attribute.multiplicity && ` [${attribute.multiplicity}]`}
            {attribute.isStatic && ' {static}'}
            {attribute.isReadonly && ' {readonly}'}
            {attribute.defaultValue && ` = ${attribute.defaultValue}`}
          </NodeLine>
        ))}
      </NodeSection>

      {/* Operations Section */}
      <NodeSection isEmpty={!element.operations || element.operations.length === 0}>
        {element.operations?.map(operation => (
          <NodeLine key={operation.id} isAbstract={operation.isAbstract}>
            {operation.name}({formatParameters(operation.parameters)})
            {operation.returnType && `: ${formatTypeName(operation.returnType)}`}
            {operation.isStatic && ' {static}'}
            {operation.isAbstract && ' {abstract}'}
          </NodeLine>
        ))}
      </NodeSection>
    </BaseDatastructureNode>
  )
}
