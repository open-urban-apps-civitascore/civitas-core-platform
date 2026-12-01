'use client'

import { Settings } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { Badge } from '@/components/ui/badge'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ReadOnlyReason } from '../../types/session'
import { SidePanel } from '../layout/SidePanel'
import { EdgePropertyEditor } from './EdgePropertyEditor'
import { NodePropertyEditor } from './NodePropertyEditor'

interface PropertyInspectorProps {
  readOnlyReason?: ReadOnlyReason
  isInitiallyCollapsed?: boolean
  className?: string
}

export const PropertyInspector: React.FC<PropertyInspectorProps> = props => {
  const { readOnlyReason, isInitiallyCollapsed, className } = props
  const { selectedNode, selectedEdge } = useActiveDiagram()
  const { isReadOnly } = useReadOnly()
  const tSidePanel = useTranslations('datastructureEditor.sidePanel')
  const t = useTranslations('datastructureEditor.inspector')

  return (
    <SidePanel
      side="right"
      collapseLabel={tSidePanel('collapseProperties')}
      expandLabel={tSidePanel('expandProperties')}
      openRequestKey={selectedEdge?.id ?? null}
      isInitiallyCollapsed={isInitiallyCollapsed}
      className={className}
    >
      <div className="flex items-center gap-2 border-b p-3 pr-10">
        <h3 className="text-sm font-semibold">{t('title')}</h3>
        {isReadOnly && <Badge variant="secondary">{t('readOnly')}</Badge>}
      </div>

      <div className="p-4">
        {selectedNode && (
          <NodePropertyEditor key={selectedNode.id} node={selectedNode} readOnlyReason={readOnlyReason} />
        )}

        {/* The key restarts the editor state when another edge is selected. */}
        {selectedEdge && <EdgePropertyEditor key={selectedEdge.id} edge={selectedEdge} />}

        {!selectedNode && !selectedEdge && (
          <div className="py-8 text-center text-gray-500">
            <Settings size={48} className="mx-auto mb-3 opacity-30" />
            <p className="text-sm">{t('noSelection')}</p>
            <p className="mt-1 text-xs">{t('noSelectionHint')}</p>
          </div>
        )}
      </div>
    </SidePanel>
  )
}
