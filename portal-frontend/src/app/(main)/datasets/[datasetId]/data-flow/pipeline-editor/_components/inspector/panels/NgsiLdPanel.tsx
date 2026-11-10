'use client'

/**
 * NgsiLdPanel Component
 *
 * Inspector panel for NGSI-LD storage nodes. Configures the data structure version that describes
 * the entities and the NGSI-LD entity type. The notification allowlist is a setting of the named
 * NGSI-LD API (R-49).
 *
 */

import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useId, useRef, useState } from 'react'

import {
  DataModelImportModal,
  type SelectedDatastructureVersion,
} from '@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'

import { useActivePipeline } from '../../../_hooks/use-active-pipeline'
import { parseCompositeKey, useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import {
  isNgsiLdCoreTerm,
  isNgsiLdNodeConfigured,
  isValidNgsiLdEntityType,
  MAX_NGSI_LD_ENTITY_TYPE_LENGTH,
  toNgsiLdEntityType,
} from '../../../_services/ngsiLdService'
import type { NgsiLdNodeData } from '../../../_types/nodes'
import { EntityMetadata } from '../components/EntityMetadata'

interface NgsiLdPanelProps {
  data: NgsiLdNodeData
  onUpdate: (data: Partial<NgsiLdNodeData>) => void
  isLocked: boolean
}

/** The ids of the shown error messages for `aria-describedby`, or undefined when no message shows. */
const describedBy = (...ids: (string | false)[]): string | undefined => {
  const shownIds = ids.filter(id => id !== false)
  return shownIds.length > 0 ? shownIds.join(' ') : undefined
}

export const NgsiLdPanel: React.FC<NgsiLdPanelProps> = ({ data, onUpdate, isLocked }) => {
  const t = useTranslations('pipelineEditor')
  const tStatus = useTranslations('common.status')
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const { selectedNode, pipelineWithOtherNgsiLdVersion, ngsiLdStorageToShare, pipelinesSharingNgsiLdStorage } =
    useActivePipeline()
  const messageIdPrefix = useId()
  const entityTypeInvalidId = `${messageIdPrefix}-entity-type-invalid`
  const entityTypeConflictId = `${messageIdPrefix}-entity-type-conflict`
  const [isImportModalOpen, setIsImportModalOpen] = useState(false)
  // The version whose data structure name becomes the default entity type once it is loaded.
  const versionAwaitingDefaultType = useRef<string | null>(null)

  const entityType = data.ngsiLdEntityType ?? ''
  const hasInvalidEntityType = entityType !== '' && !isValidNgsiLdEntityType(entityType)
  // Several Data storages can have the same entity type (D5), but only with one data structure version (D6).
  const conflictingPipeline =
    selectedNode && !hasInvalidEntityType ? pipelineWithOtherNgsiLdVersion(selectedNode.id, entityType, data) : null
  // Several pipelines can write into one NGSI-LD Data storage (decision E10).
  const storageToShare = selectedNode && !hasInvalidEntityType ? ngsiLdStorageToShare(selectedNode.id) : null
  const sharingPipelines = pipelinesSharingNgsiLdStorage(data.entityId)

  const {
    name: dataStructureName,
    versionNumber,
    status: dataStructureVersionStatus,
  } = useDatastructureVersionInfo(data.dataStructureVersionId)

  const update = useCallback(
    (changes: Partial<NgsiLdNodeData>) => {
      const next = { ...data, ...changes }
      onUpdate({ ...changes, configured: isNgsiLdNodeConfigured(next) })
    },
    [data, onUpdate],
  )

  useEffect(() => {
    if (!dataStructureName || versionAwaitingDefaultType.current !== data.dataStructureVersionId) return
    versionAwaitingDefaultType.current = null
    if (entityType === '') update({ ngsiLdEntityType: toNgsiLdEntityType(dataStructureName) })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dataStructureName, data.dataStructureVersionId])

  const handleSelectVersion = useCallback(
    (selection: Record<string, boolean>, selectedVersion?: SelectedDatastructureVersion) => {
      const selectedKey = Object.keys(selection).find(key => selection[key])
      if (selectedKey && parseCompositeKey(selectedKey) && selectedVersion) {
        if (entityType === '') versionAwaitingDefaultType.current = selectedKey
        update({ dataStructureVersionId: selectedKey, dataStructureUrn: selectedVersion.modelUrn })
      }
      setIsImportModalOpen(false)
    },
    [entityType, update],
  )

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <Label>{t('ngsiLdPanel.dataStructureVersion')}</Label>
        <Button
          variant="outline"
          size="sm"
          className="w-full"
          onClick={() => setIsImportModalOpen(true)}
          disabled={isLocked}
        >
          {data.dataStructureVersionId
            ? t('geoPersistencePanel.changeDataStructure')
            : t('geoPersistencePanel.importDataStructure')}
        </Button>
      </div>

      {data.dataStructureVersionId && (
        <EntityMetadata
          title={t('geoPersistencePanel.details')}
          items={[
            { label: t('geoPersistencePanel.dataStructureName'), value: dataStructureName },
            { label: t('geoPersistencePanel.versionNumber'), value: versionNumber },
            {
              label: t('geoPersistencePanel.status'),
              value: dataStructureVersionStatus ? tStatus(dataStructureVersionStatus) : undefined,
            },
          ]}
        />
      )}

      <div className="space-y-2">
        <Label htmlFor="ngsiLdEntityType">{t('ngsiLdPanel.entityType')}</Label>
        <Input
          id="ngsiLdEntityType"
          value={entityType}
          onChange={e => update({ ngsiLdEntityType: e.target.value })}
          placeholder={t('ngsiLdPanel.entityTypePlaceholder')}
          maxLength={MAX_NGSI_LD_ENTITY_TYPE_LENGTH}
          disabled={isLocked}
          aria-invalid={hasInvalidEntityType || conflictingPipeline !== null}
          aria-describedby={describedBy(
            hasInvalidEntityType && entityTypeInvalidId,
            conflictingPipeline !== null && entityTypeConflictId,
          )}
        />
        {hasInvalidEntityType && (
          <p id={entityTypeInvalidId} className="text-xs text-destructive">
            {t(isNgsiLdCoreTerm(entityType) ? 'ngsiLdPanel.entityTypeCoreTerm' : 'ngsiLdPanel.entityTypeInvalid')}
          </p>
        )}
        {conflictingPipeline !== null && (
          <p id={entityTypeConflictId} className="text-xs text-destructive">
            {t('validation.messages.ngsiLdEntityTypeVersionConflict', { entityType, pipeline: conflictingPipeline })}
          </p>
        )}
        {storageToShare !== null && (
          <div className="space-y-2">
            <p className="text-xs text-muted-foreground">
              {t('ngsiLdPanel.shareStorageHint', { pipeline: storageToShare.pipelineName })}
            </p>
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => onUpdate(storageToShare.fields)}
              disabled={isLocked}
            >
              {t('ngsiLdPanel.shareStorage')}
            </Button>
          </div>
        )}
        {sharingPipelines.length > 0 && (
          <p className="text-xs text-muted-foreground">
            {t('ngsiLdPanel.sharedStorageHint', { pipelines: sharingPipelines.map(name => `"${name}"`).join(', ') })}
          </p>
        )}
      </div>

      {canReadDatastructures && (
        <DataModelImportModal
          open={isImportModalOpen}
          onOpenChange={setIsImportModalOpen}
          selectedVersion={data.dataStructureVersionId ?? null}
          datasourceTitle={entityType || t('ngsiLdPanel.title')}
          onSelectVersion={handleSelectVersion}
        />
      )}
    </div>
  )
}
