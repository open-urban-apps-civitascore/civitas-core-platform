'use client'

import { ChevronDown } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'

import { ELEMENT_COLORS } from '../../constants/attributeTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useNodeHighlight } from '../../hooks/use-node-highlight'

interface ElementsAndReferencesSectionProps {
  isInitiallyCollapsed?: boolean
}

export const ElementsAndReferencesSection = (props: ElementsAndReferencesSectionProps) => {
  const { isInitiallyCollapsed = false } = props
  const t = useTranslations('datastructureEditor.elementsAndReferences')
  const { diagram } = useActiveDiagram()
  const { setHighlightedNodeIds } = useNodeHighlight()
  const [isHovered, setIsHovered] = useState(false)

  return (
    <Collapsible defaultOpen={!isInitiallyCollapsed} asChild>
      <section
        className="group/elements mt-auto flex flex-col gap-3 border-t p-4"
        data-testid="elementsAndReferencesSection"
      >
        <h3 className="text-sm font-semibold">
          <CollapsibleTrigger asChild>
            <button type="button" className="flex w-full items-center justify-between gap-2 text-left">
              {t('title')}
              <ChevronDown
                aria-hidden
                className="size-4 shrink-0 transition-transform group-data-[state=open]/elements:rotate-180"
              />
            </button>
          </CollapsibleTrigger>
        </h3>
        <CollapsibleContent>
          {/* While hovered, the group has the same halo as its elements on the canvas. */}
          <div
            className="flex items-center justify-between gap-2 rounded-lg border px-3 py-2.5 transition-shadow"
            style={{ boxShadow: isHovered ? ELEMENT_COLORS.selected.shadow : undefined }}
            onMouseEnter={() => {
              setIsHovered(true)
              setHighlightedNodeIds(new Set(diagram.nodes.map(node => node.id)))
            }}
            onMouseLeave={() => {
              setIsHovered(false)
              setHighlightedNodeIds(new Set())
            }}
          >
            <span className="truncate text-sm font-semibold">{t('localElements')}</span>
            <span className="rounded-md bg-muted px-2 py-0.5 text-xs font-semibold">{diagram.nodes.length}</span>
          </div>
        </CollapsibleContent>
      </section>
    </Collapsible>
  )
}
