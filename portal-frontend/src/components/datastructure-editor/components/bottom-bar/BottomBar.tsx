'use client'

import { Panel } from '@xyflow/react'
import { Import, ListChevronsDownUp, SquarePlus } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode } from 'react'

import { Button } from '@/components/ui/button'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'

import { ELEMENT_COLORS } from '../../constants/attributeTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useCanvasActions } from '../../hooks/use-canvas-actions'
import { useNodeExpansion } from '../../hooks/use-node-expansion'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'

interface BottomBarProps {
  onAddElement: (elementType: ElementType) => void
}

interface BarEntryProps {
  hint: string
  children: ReactNode
}

// The span keeps the tooltip working on a disabled button.
const BarEntry = (props: BarEntryProps) => {
  const { hint, children } = props
  return (
    <Tooltip>
      <TooltipTrigger asChild>
        <span className="flex">{children}</span>
      </TooltipTrigger>
      <TooltipContent>{hint}</TooltipContent>
    </Tooltip>
  )
}

interface AddElementButtonProps {
  elementType: ElementType
  label: string
  onAddElement: (elementType: ElementType) => void
}

const AddElementButton = (props: AddElementButtonProps) => {
  const { elementType, label, onAddElement } = props
  const { isReadOnly } = useReadOnly()
  const colors = ELEMENT_COLORS[elementType]
  return (
    <Button
      type="button"
      variant="ghost"
      size="sm"
      disabled={isReadOnly}
      onClick={() => onAddElement(elementType)}
      className="h-7 px-2 text-xs font-normal"
    >
      <SquarePlus className="size-5" style={{ color: colors.border, fill: colors.background }} />
      {label}
    </Button>
  )
}

export const BottomBar = (props: BottomBarProps) => {
  const { onAddElement } = props
  const t = useTranslations('datastructureEditor.bottomBar')
  const { isReadOnly } = useReadOnly()
  const { onImportFileClick } = useCanvasActions()
  const { diagram } = useActiveDiagram()
  const { isAllCollapsed, setAllCollapsed } = useNodeExpansion()
  const nodeIds = diagram.nodes.map(node => node.id)
  const isEveryNodeCollapsed = isAllCollapsed(nodeIds)

  return (
    <Panel position="bottom-center">
      <div className="flex items-center gap-1 rounded-lg border bg-white px-2 py-1 shadow-sm" data-testid="bottomBar">
        <BarEntry hint={t('addClassHint')}>
          <AddElementButton elementType="class" label={t('addClass')} onAddElement={onAddElement} />
        </BarEntry>
        <BarEntry hint={t('addEnumerationHint')}>
          <AddElementButton elementType="enumeration" label={t('addEnumeration')} onAddElement={onAddElement} />
        </BarEntry>
        <BarEntry hint={t('importHint')}>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={isReadOnly}
            onClick={onImportFileClick}
            className="h-7 px-2 text-xs font-normal"
          >
            <Import className="size-5 text-gray-600" />
            {t('importFile')}
          </Button>
        </BarEntry>
        <div className="mx-1 h-5 w-px bg-gray-200" aria-hidden="true" />
        {/* Enabled in a read-only version too. */}
        <BarEntry hint={t('collapseHint')}>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            aria-pressed={isEveryNodeCollapsed}
            onClick={() => setAllCollapsed(!isEveryNodeCollapsed, nodeIds)}
            className="h-7 px-2 text-xs font-normal aria-pressed:bg-gray-100"
          >
            <ListChevronsDownUp className="size-5 text-gray-600" />
            {t('collapse')}
          </Button>
        </BarEntry>
      </div>
    </Panel>
  )
}
