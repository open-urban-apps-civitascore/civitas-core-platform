'use client'

import { Settings } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { SidePanel } from '../layout/SidePanel'
import { EdgePropertyEditor } from './EdgePropertyEditor'
import { NodePropertyEditor } from './NodePropertyEditor'

interface PropertyInspectorProps {
  className?: string
}

export const PropertyInspector: React.FC<PropertyInspectorProps> = ({ className }) => {
  const { selectedNode, selectedEdge } = useActiveDiagram()
  const t = useTranslations('datastructureEditor.sidePanel')

  // Get the currently selected element
  const selectedElement = selectedNode || selectedEdge

  return (
    <SidePanel
      side="right"
      collapseLabel={t('collapseProperties')}
      expandLabel={t('expandProperties')}
      className={className}
    >
      {/* Header */}
      <div className="flex items-center gap-2 p-3 pr-10 border-b border-gray-200 bg-gray-50">
        <Settings size={16} className="text-gray-600" />
        <h3 className="font-semibold text-sm text-gray-700">Properties</h3>
      </div>

      {/* Content */}
      <div className="p-4">
        {selectedNode && (
          <div>
            <div className="mb-4">
              <h4 className="font-medium text-sm text-gray-700 mb-2">
                {selectedNode.data.element.type === 'class' && 'Class Properties'}
                {selectedNode.data.element.type === 'interface' && 'Interface Properties'}
                {selectedNode.data.element.type === 'abstractClass' && 'Abstract Class Properties'}
                {selectedNode.data.element.type === 'enumeration' && 'Enumeration Properties'}
              </h4>
            </div>
            <NodePropertyEditor node={selectedNode} />
          </div>
        )}

        {selectedEdge && (
          <div>
            <div className="mb-4">
              <h4 className="font-medium text-sm text-gray-700 mb-2">Relationship Properties</h4>
            </div>
            <EdgePropertyEditor edge={selectedEdge} />
          </div>
        )}

        {!selectedElement && (
          <div className="text-center py-8 text-gray-500">
            <Settings size={48} className="mx-auto mb-3 opacity-30" />
            <p className="text-sm">No element selected</p>
            <p className="text-xs mt-1">Click on a UML element to edit its properties</p>
          </div>
        )}
      </div>
    </SidePanel>
  )
}
