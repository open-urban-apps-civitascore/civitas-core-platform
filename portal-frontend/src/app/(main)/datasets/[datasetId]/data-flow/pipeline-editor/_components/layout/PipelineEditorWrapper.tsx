'use client'

/**
 * PipelineEditorWrapper Component
 *
 * Client-side wrapper that decides whether the editor is read-only.
 *
 */

import { useParams } from 'next/navigation'

import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'

import { useEditorLoadError } from '../../_hooks/use-editor-load-error'
import { ReadOnlyProvider } from '../../_hooks/use-pipeline-read-only'
import { PipelineEditorLayout } from './PipelineEditorLayout'

// ============================================================================
// Props
// ============================================================================

interface PipelineEditorWrapperProps {
  className?: string
}

// ============================================================================
// Component
// ============================================================================

/**
 * Wrapper component that provides the read-only state.
 *
 */
export const PipelineEditorWrapper: React.FC<PipelineEditorWrapperProps> = ({ className = '' }) => {
  const params = useParams<{ datasetId: string }>()

  const { canEditPipeline: canEdit, canCreatePipeline: canCreate } = useDatasetPermissionsById(params.datasetId)
  const hasLoadError = useEditorLoadError(params.datasetId)

  return (
    <ReadOnlyProvider isReadOnly={(!canEdit && !canCreate) || hasLoadError}>
      <PipelineEditorLayout className={className} />
    </ReadOnlyProvider>
  )
}
