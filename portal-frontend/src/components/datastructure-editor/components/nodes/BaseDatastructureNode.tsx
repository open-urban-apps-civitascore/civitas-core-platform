'use client'

import { Handle, Position, useNodeId } from '@xyflow/react'
import { ChevronDown, ChevronRight, Minus } from 'lucide-react'
import { useTranslations } from 'next-intl'
import type { CSSProperties, MouseEvent, ReactNode } from 'react'

import { ELEMENT_COLORS, NODE_DIMENSIONS } from '../../constants/attributeTypes'
import { useInvalidNodeIds } from '../../hooks/use-invalid-node-ids'
import { useNodeExpansion } from '../../hooks/use-node-expansion'
import { useNodeHighlight } from '../../hooks/use-node-highlight'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'

interface BaseDatastructureNodeProps {
  elementType: ElementType
  isSelected: boolean
  stereotype?: string
  name: string
  // The diagram's designated root class. Its header says "root class".
  isRoot?: boolean
  // The node contains parts, which its branch button hides and shows.
  hasBranch?: boolean
  hiddenBranchCount?: number
  // Collapsed containers that hide parts of this node although it is expanded.
  hidingBranchIds?: string[]
  children: ReactNode
  className?: string
}

interface NodeStyleOptions {
  isSelected: boolean
  isInvalid: boolean
  isReadOnly: boolean
  isCollapsed: boolean
  isHighlighted: boolean
}

const getBorderColor = (elementType: ElementType, isSelected: boolean, isInvalid: boolean): string => {
  if (isInvalid) return ELEMENT_COLORS.invalid.border
  if (isSelected) return ELEMENT_COLORS.selected.border
  return ELEMENT_COLORS[elementType].border
}

// A highlighted node gets only the halo of a selected one.
const getBoxShadow = (isSelected: boolean, isInvalid: boolean, isHighlighted: boolean): string => {
  if (isHighlighted) return ELEMENT_COLORS.selected.shadow
  if (!isSelected) return 'none'
  if (isInvalid) return ELEMENT_COLORS.invalid.selectedShadow
  return ELEMENT_COLORS.selected.shadow
}

// One pixel larger than React Flow's default.
const HANDLE_STYLE: CSSProperties = { width: 7, height: 7 }

// Get styling for a node based on type and state
export const getNodeStyle = (elementType: ElementType, options: NodeStyleOptions): CSSProperties => {
  const { isSelected, isInvalid, isReadOnly, isCollapsed, isHighlighted } = options
  return {
    background: isReadOnly ? ELEMENT_COLORS.readOnly.background : ELEMENT_COLORS[elementType].background,
    border: `${isSelected ? 2 : 1.5}px solid ${getBorderColor(elementType, isSelected, isInvalid)}`,
    borderRadius: '8px',
    minWidth: NODE_DIMENSIONS.minWidth,
    fontSize: '12px',
    color: ELEMENT_COLORS[elementType].text,
    boxShadow: getBoxShadow(isSelected, isInvalid, isHighlighted),
    transition: 'box-shadow 0.2s ease, border-color 0.2s ease',
    display: 'flex',
    flexDirection: 'column',
    // Match ReactFlow's minimum height, but let a collapsed node shrink to its header.
    minHeight: isCollapsed ? undefined : '80px',
    height: '100%',
  }
}

// Base node component with standard UML structure
export const BaseDatastructureNode: React.FC<BaseDatastructureNodeProps> = ({
  elementType,
  isSelected,
  stereotype,
  name,
  isRoot = false,
  hasBranch = false,
  hiddenBranchCount = 0,
  hidingBranchIds = [],
  children,
  className = '',
}) => {
  const t = useTranslations('datastructureEditor.node')
  const nodeId = useNodeId()
  const invalidNodeIds = useInvalidNodeIds()
  const { isReadOnly } = useReadOnly()
  const { isNodeCollapsed, toggleNode, isBranchCollapsed, toggleBranch, expandBranches } = useNodeExpansion()
  const isInvalid = nodeId !== null && invalidNodeIds.has(nodeId)
  const isCollapsed = nodeId !== null && isNodeCollapsed(nodeId)
  const isBranchShown = (nodeId === null || !isBranchCollapsed(nodeId)) && hidingBranchIds.length === 0
  const { highlightedNodeIds } = useNodeHighlight()
  const isHighlighted = nodeId !== null && highlightedNodeIds.has(nodeId)
  // While a group is highlighted, no node shows that it is selected.
  const isSelectionShown = isSelected && highlightedNodeIds.size === 0
  const isRootClass = isRoot && elementType === 'class'
  const kind = isRootClass ? t('kind.rootClass') : t(`kind.${elementType}`)
  // A stereotype that repeats the kind, like "<<enumeration>>", is not shown.
  const shownStereotype = stereotype === `<<${elementType}>>` ? undefined : stereotype

  const handleToggle = (event: MouseEvent) => {
    event.stopPropagation()
    if (nodeId !== null) toggleNode(nodeId)
  }

  const handleBranchToggle = (event: MouseEvent) => {
    event.stopPropagation()
    if (nodeId === null) return
    if (hidingBranchIds.length > 0) {
      expandBranches(hidingBranchIds)
    } else {
      toggleBranch(nodeId)
    }
  }

  return (
    <div
      className={`datastructure-node ${className}`}
      style={getNodeStyle(elementType, {
        isSelected: isSelectionShown,
        isInvalid,
        isReadOnly,
        isCollapsed,
        isHighlighted,
      })}
    >
      <Handle type="source" position={Position.Left} id="left" style={HANDLE_STYLE} />
      <Handle type="source" position={Position.Right} id="right" style={HANDLE_STYLE} />

      <div
        className="node-header"
        style={{
          position: 'relative',
          minHeight: NODE_DIMENSIONS.headerHeight,
          padding: `${NODE_DIMENSIONS.sectionPadding}px 28px`,
          borderBottom: isCollapsed
            ? 'none'
            : `${NODE_DIMENSIONS.separatorHeight}px solid ${ELEMENT_COLORS[elementType].border}`,
          textAlign: 'center',
          fontWeight: 'bold',
          display: 'flex',
          flexDirection: 'column',
          justifyContent: 'center',
          cursor: 'grab',
        }}
      >
        <div
          style={{
            fontSize: '10px',
            marginBottom: '2px',
            fontStyle: 'italic',
            fontWeight: isRootClass ? 700 : 500,
            // A read-only node keeps the text color.
            color: isReadOnly ? undefined : ELEMENT_COLORS[elementType].kind,
          }}
        >
          {kind}
        </div>
        {shownStereotype && (
          <div style={{ fontSize: '10px', marginBottom: '2px', fontStyle: 'italic' }}>{shownStereotype}</div>
        )}
        <div style={{ fontStyle: elementType === 'interface' ? 'italic' : 'normal' }}>{name}</div>
        <button
          type="button"
          className="nodrag absolute right-1.5 top-1/2 -translate-y-1/2 rounded p-0.5 hover:bg-black/5"
          onClick={handleToggle}
          aria-label={isCollapsed ? t('expand', { name }) : t('collapse', { name })}
          aria-expanded={!isCollapsed}
        >
          {isCollapsed ? <ChevronRight size={14} /> : <ChevronDown size={14} />}
        </button>
      </div>

      {!isCollapsed && children}

      {hasBranch && (
        <button
          type="button"
          className="nodrag absolute -right-2.5 top-[calc(50%+10px)] flex h-5 min-w-5 items-center justify-center rounded-full border border-gray-300 bg-white px-0.5 text-[9px] font-medium text-gray-700 shadow-sm hover:bg-gray-50"
          onClick={handleBranchToggle}
          aria-label={
            isBranchShown ? t('collapseBranch', { name }) : t('expandBranch', { name, count: hiddenBranchCount })
          }
          aria-expanded={isBranchShown}
        >
          {isBranchShown ? <Minus size={10} /> : `+${hiddenBranchCount}`}
        </button>
      )}
    </div>
  )
}

// Helper component for node sections (attributes, operations, literals)
export const NodeSection: React.FC<{
  children: ReactNode
  isEmpty?: boolean
}> = ({ children, isEmpty = false }) => {
  if (isEmpty) return null

  return (
    // The header already draws the line above the first section, a line only separates sections.
    <div
      className="node-section [.node-section+&]:border-t [.node-section+&]:border-[#ccc]"
      style={{
        padding: `${NODE_DIMENSIONS.sectionPadding}px`,
        minHeight: NODE_DIMENSIONS.lineHeight,
        flex: 1, // Fill remaining space
      }}
    >
      {children}
    </div>
  )
}

// Helper component for individual lines in node sections
export const NodeLine: React.FC<{
  children: ReactNode
  isAbstract?: boolean
  className?: string
}> = ({ children, isAbstract = false, className = '' }) => {
  return (
    <div
      className={`node-line ${className}`}
      style={{
        lineHeight: `${NODE_DIMENSIONS.lineHeight}px`,
        fontStyle: isAbstract ? 'italic' : 'normal',
        padding: '1px 0',
      }}
    >
      {children}
    </div>
  )
}
