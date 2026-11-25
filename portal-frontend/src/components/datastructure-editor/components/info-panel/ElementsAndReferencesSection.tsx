'use client'

import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { ELEMENT_COLORS } from '../../constants/attributeTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useNodeHighlight } from '../../hooks/use-node-highlight'

export const ElementsAndReferencesSection = () => {
  const t = useTranslations('datastructureEditor.elementsAndReferences')
  const { diagram } = useActiveDiagram()
  const { setHighlightedNodeIds } = useNodeHighlight()
  const [isHovered, setIsHovered] = useState(false)

  return (
    <section className="mt-auto flex flex-col gap-3 border-t p-4" data-testid="elementsAndReferencesSection">
      <h3 className="text-sm font-semibold">{t('title')}</h3>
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
    </section>
  )
}
