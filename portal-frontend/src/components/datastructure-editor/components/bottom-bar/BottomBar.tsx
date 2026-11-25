'use client'

import { Panel } from '@xyflow/react'
import { Import, ListChevronsDownUp, ListTree, Loader2 } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode, useState } from 'react'

import { Button } from '@/components/ui/button'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useCanvasActions } from '../../hooks/use-canvas-actions'
import { useNodeExpansion } from '../../hooks/use-node-expansion'
import { useReadOnly } from '../../hooks/use-read-only'
import { collectPartsByContainer } from '../../services/containment'
import type { ElementType } from '../../types/elements'
import { AddElementIcon } from './AddElementIcon'
import { ImportMenu } from './ImportMenu'

interface BottomBarProps {
  onAddElement: (elementType: ElementType) => void
}

interface BarEntryProps {
  label: string
  hint: string
  // Hides the tooltip, e.g. while a menu of the entry is open.
  isTooltipHidden?: boolean
  children: ReactNode
}

// The span keeps the tooltip working on a disabled button.
const BarEntry = (props: BarEntryProps) => {
  const { label, hint, isTooltipHidden = false, children } = props
  const [isTooltipOpen, setIsTooltipOpen] = useState(false)
  return (
    <Tooltip open={isTooltipOpen && !isTooltipHidden} onOpenChange={setIsTooltipOpen}>
      <TooltipTrigger asChild>
        <span className="flex">{children}</span>
      </TooltipTrigger>
      <TooltipContent>
        <p className="font-medium">{label}</p>
        <p>{hint}</p>
      </TooltipContent>
    </Tooltip>
  )
}

// On a narrow canvas only the icon is shown, the label stays for screen readers.
interface BarLabelProps {
  children: string
}

const BarLabel = (props: BarLabelProps) => <span className="@max-3xl:sr-only">{props.children}</span>

interface AddElementButtonProps {
  elementType: ElementType
  label: string
  onAddElement: (elementType: ElementType) => void
}

const AddElementButton = (props: AddElementButtonProps) => {
  const { elementType, label, onAddElement } = props
  const { isReadOnly } = useReadOnly()
  return (
    <Button
      type="button"
      variant="ghost"
      size="sm"
      disabled={isReadOnly}
      onClick={() => onAddElement(elementType)}
      className="h-7 px-2 text-xs font-normal"
    >
      <AddElementIcon elementType={elementType} />
      <BarLabel>{label}</BarLabel>
    </Button>
  )
}

export const BottomBar = (props: BottomBarProps) => {
  const { onAddElement } = props
  const t = useTranslations('datastructureEditor.bottomBar')
  const { onImportFileClick } = useCanvasActions()
  const [isImportMenuOpen, setIsImportMenuOpen] = useState(false)
  const { diagram } = useActiveDiagram()
  const { isAllCollapsed, setAllCollapsed, areAllBranchesCollapsed, setAllBranchesCollapsed } = useNodeExpansion()
  const nodeIds = diagram.nodes.map(node => node.id)
  const isEveryNodeCollapsed = isAllCollapsed(nodeIds)
  const containerIds = [...collectPartsByContainer(diagram).keys()]
  const isEveryBranchCollapsed = areAllBranchesCollapsed(containerIds)

  return (
    <Panel position="bottom-center">
      <div className="flex items-center gap-1 rounded-lg border bg-white px-2 py-1 shadow-sm" data-testid="bottomBar">
        <BarEntry label={t('addClass')} hint={t('addClassHint')}>
          <AddElementButton elementType="class" label={t('addClass')} onAddElement={onAddElement} />
        </BarEntry>
        <BarEntry label={t('addEnumeration')} hint={t('addEnumerationHint')}>
          <AddElementButton elementType="enumeration" label={t('addEnumeration')} onAddElement={onAddElement} />
        </BarEntry>
        <BarEntry label={t('import')} hint={t('importHint')} isTooltipHidden={isImportMenuOpen}>
          <ImportMenu
            onImportFile={onImportFileClick}
            onOpenChange={setIsImportMenuOpen}
            renderTrigger={({ isLoading, isDisabled }) => (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                disabled={isDisabled}
                className="h-7 px-2 text-xs font-normal"
              >
                {isLoading ? (
                  <Loader2 className="size-5 animate-spin text-gray-600" />
                ) : (
                  <Import className="size-5 text-gray-600" />
                )}
                <BarLabel>{t('import')}</BarLabel>
              </Button>
            )}
          />
        </BarEntry>
        <div className="mx-1 h-5 w-px bg-gray-200" aria-hidden="true" />
        {/* Enabled in a read-only version too. */}
        <BarEntry label={t('collapse')} hint={t('collapseHint')}>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            aria-pressed={isEveryNodeCollapsed}
            onClick={() => setAllCollapsed(!isEveryNodeCollapsed, nodeIds)}
            className="h-7 px-2 text-xs font-normal aria-pressed:bg-gray-100"
          >
            <ListChevronsDownUp className="size-5 text-gray-600" />
            <BarLabel>{t('collapse')}</BarLabel>
          </Button>
        </BarEntry>
        <BarEntry label={t('collapseBranches')} hint={t('collapseBranchesHint')}>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            aria-pressed={isEveryBranchCollapsed}
            onClick={() => setAllBranchesCollapsed(!isEveryBranchCollapsed, containerIds)}
            className="h-7 px-2 text-xs font-normal aria-pressed:bg-gray-100"
          >
            <ListTree className="size-5 text-gray-600" />
            <BarLabel>{t('collapseBranches')}</BarLabel>
          </Button>
        </BarEntry>
      </div>
    </Panel>
  )
}
