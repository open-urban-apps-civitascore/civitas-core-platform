'use client'

/**
 * PipelineInspector Component
 *
 * Right sidebar for node configuration and property editing.
 * Uses the shared InspectorShell for chrome (resize, header, empty state);
 * routes to the appropriate domain panel based on the selected node's registry entry.
 * Shows validation results when the user clicks Validate.
 *
 */

import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useState } from 'react'

import { DataStorageModal } from '@/app/(main)/datasets/[datasetId]/components/data-storage/DataStorageModal'
import { InspectorShell } from '@/components/node-editor/inspector/InspectorShell'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { useFocusReturn } from '@/hooks/use-focus-return'
import { isActiveDataSink } from '@/utils/dataStorages'

import { getNodeDef, getNodeDefForData } from '../../_config/nodeRegistry'
import { LAYOUT_DIMENSIONS } from '../../_constants/pipelineStyles'
import { useActivePipeline } from '../../_hooks/use-active-pipeline'
import { useDatasetStorages } from '../../_hooks/use-dataset-storages'
import { useNodeName } from '../../_hooks/use-node-name'
import { useReadOnly } from '../../_hooks/use-pipeline-read-only'
import type { PipelineNodeData } from '../../_types/nodes'
import { InspectorHeader } from './components/InspectorHeader'
import { ValidationPanel } from './validation'

// ============================================================================
// Props
// ============================================================================

interface PipelineInspectorProps {
  className?: string
}

// ============================================================================
// Component
// ============================================================================

export const PipelineInspector: React.FC<PipelineInspectorProps> = ({ className = '' }) => {
  const t = useTranslations('pipelineEditor')
  const nodeNameOf = useNodeName()
  const { pipeline, selectedNode, selectedEdge, updateNode, shouldShowValidationPanel, validationResult } =
    useActivePipeline()
  const { isReadOnly } = useReadOnly()
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canEditDataStorages, canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const { dataSinkOfNode } = useDatasetStorages()
  const [isStorageModalOpen, setIsStorageModalOpen] = useState(false)
  const { returnFocusRef: storageMenuTriggerRef, handleCloseAutoFocus } = useFocusReturn()

  const selectedStorage = selectedNode ? dataSinkOfNode(selectedNode) : undefined
  const canEditSelectedStorage =
    !!selectedStorage && isActiveDataSink(selectedStorage) && canEditDataStorages && !isReadOnly

  const handleNodeUpdate = useCallback(
    (data: Partial<PipelineNodeData>) => {
      if (isReadOnly) return
      if (selectedNode) {
        updateNode(selectedNode.id, data)
      }
    },
    [isReadOnly, selectedNode, updateNode],
  )

  const nodeName = (nodeId: string): string => {
    const node = pipeline?.nodes.find(candidate => candidate.id === nodeId)
    if (!node) return nodeId
    return nodeNameOf(node)
  }

  // Render the appropriate panel by looking up the node's registry definition.
  // Adding a new node type requires no change here — only a new registry entry.
  const renderNodePanel = () => {
    if (!selectedNode?.data) return null

    const def = getNodeDefForData(selectedNode.data)
    if (!def) return null

    const { InspectorPanel, isPanelReadonly } = def
    const isLocked = !isPanelReadonly && isReadOnly

    return <InspectorPanel data={selectedNode.data} onUpdate={handleNodeUpdate} isLocked={isLocked} />
  }

  const shellWidthProps = {
    initialWidth: LAYOUT_DIMENSIONS.inspectorWidth,
    minWidth: LAYOUT_DIMENSIONS.inspectorMinWidth,
    maxWidth: LAYOUT_DIMENSIONS.inspectorMaxWidth,
    className,
  }

  // Validation panel takes precedence over node/edge selection.
  if (shouldShowValidationPanel && validationResult) {
    return (
      <InspectorShell title={t('validation.results')} {...shellWidthProps}>
        <ValidationPanel validationResult={validationResult} />
      </InspectorShell>
    )
  }

  if (selectedNode) {
    return (
      <InspectorShell
        title={t('inspector.properties')}
        header={
          <InspectorHeader
            nodeType={selectedNode.type}
            label={nodeNameOf(selectedNode)}
            description={selectedStorage?.description}
            isConfigured={
              getNodeDef(selectedNode.type)?.dataSinkType ? undefined : (selectedNode.data.configured as boolean)
            }
            onEditDataStorage={canEditSelectedStorage ? () => setIsStorageModalOpen(true) : undefined}
            menuTriggerRef={storageMenuTriggerRef}
          />
        }
        {...shellWidthProps}
      >
        {renderNodePanel()}
        {isStorageModalOpen && selectedStorage && (
          <DataStorageModal
            datasetId={datasetId}
            dataSinkType={selectedStorage.dataSinkType}
            dataSink={selectedStorage}
            canPickDataStructures={canReadDatastructures}
            onClose={() => setIsStorageModalOpen(false)}
            onCloseAutoFocus={handleCloseAutoFocus}
          />
        )}
      </InspectorShell>
    )
  }

  if (selectedEdge) {
    return (
      <InspectorShell title={t('inspector.edgeProperties')} {...shellWidthProps}>
        <div className="p-4">
          <div className="rounded-md border border-border bg-muted/30 p-3">
            <dl className="space-y-2">
              <div className="flex justify-between">
                <dt className="text-sm text-muted-foreground">{t('inspector.source')}</dt>
                <dd className="text-sm font-medium">{nodeName(selectedEdge.source)}</dd>
              </div>
              <div className="flex justify-between">
                <dt className="text-sm text-muted-foreground">{t('inspector.target')}</dt>
                <dd className="text-sm font-medium">{nodeName(selectedEdge.target)}</dd>
              </div>
            </dl>
          </div>
        </div>
      </InspectorShell>
    )
  }

  return (
    <InspectorShell
      title={t('inspector.properties')}
      isEmpty
      emptyMessage={t('inspector.noNodeSelected')}
      {...shellWidthProps}
    />
  )
}
