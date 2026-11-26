'use client'

import type { NodeProps } from '@xyflow/react'
import { useTranslations } from 'next-intl'

import { anyOfTypesOf, formatAttributeType } from '../../constants/attributeTypes'
import type { DatastructureNodeData } from '../../types/diagram'
import type { ClassElement } from '../../types/elements'
import { BaseDatastructureNode, NodeLine, NodeSection } from './BaseDatastructureNode'

export const ClassNode: React.FC<NodeProps> = ({ data, selected: isSelected = false }) => {
  const tTypes = useTranslations('datastructureEditor.attributeTypes')
  const nodeData = data as DatastructureNodeData
  const element = nodeData.element as ClassElement

  return (
    <BaseDatastructureNode
      elementType="class"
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
    </BaseDatastructureNode>
  )
}
