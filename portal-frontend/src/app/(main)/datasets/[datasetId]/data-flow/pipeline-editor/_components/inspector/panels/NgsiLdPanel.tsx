'use client'

/**
 * NgsiLdPanel Component
 *
 * Inspector panel for NGSI-LD storage nodes. The node picks one entity type of the Dataset's NGSI-LD
 * Data storage. The entity type's data structure is shown read-only.
 */

import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useRef, useState } from 'react'

import { DataStorageModal } from '@/app/(main)/datasets/[datasetId]/components/data-storage/DataStorageModal'
import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectSeparator, SelectTrigger, SelectValue } from '@/components/ui/select'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { DATASINK_TYPES } from '@/types/datasinks'
import { activeEntityTypesOf, entityTypeOfId } from '@/utils/dataStorages'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useDatasetStorages } from '../../../_hooks/use-dataset-storages'
import { useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import { isNgsiLdNodeConfigured } from '../../../_services/ngsiLdService'
import type { NgsiLdNodeData } from '../../../_types/nodes'
import { EntityMetadata } from '../components/EntityMetadata'

const CREATE_ENTITY_TYPE_OPTION = '__createEntityType__'

interface NgsiLdPanelProps {
  data: NgsiLdNodeData
  onUpdate: (data: Partial<NgsiLdNodeData>) => void
  isLocked: boolean
}

export const NgsiLdPanel: React.FC<NgsiLdPanelProps> = ({ data, onUpdate, isLocked }) => {
  const t = useTranslations('pipelineEditor')
  const tDataStructurePicker = useTranslations('dataStructurePicker')
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canEditDataStorages, canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const { activeDataSinkOfType } = useDatasetStorages()
  const [isStorageModalOpen, setIsStorageModalOpen] = useState(false)
  const selectTriggerRef = useRef<HTMLButtonElement>(null)

  const storage = activeDataSinkOfType(DATASINK_TYPES.NGSI_LD)
  const entityTypes = activeEntityTypesOf(storage)
  const selectedEntityType = data.entityTypeId ? entityTypeOfId(storage, data.entityTypeId) : undefined
  const dataStructureVersion = selectedEntityType?.dataStructureVersion
  const compositeKey = dataStructureVersion
    ? `${dataStructureVersion.dataStructureId}/${dataStructureVersion.id}`
    : undefined
  const canCreateEntityType = !!storage && canEditDataStorages && canReadDatastructures && !isLocked

  const {
    name: dataStructureName,
    versionNumber,
    status: dataStructureVersionStatus,
  } = useDatastructureVersionInfo(compositeKey)

  const handleEntityTypeChange = useCallback(
    (value: string) => {
      if (value === CREATE_ENTITY_TYPE_OPTION) {
        setIsStorageModalOpen(true)
        return
      }
      onUpdate({ entityTypeId: value, configured: isNgsiLdNodeConfigured({ entityTypeId: value }) })
    },
    [onUpdate],
  )

  // The modal opens from a list item that is gone once it closes.
  const handleModalCloseAutoFocus = (event: Event) => {
    event.preventDefault()
    selectTriggerRef.current?.focus()
  }

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <Label htmlFor="ngsi-ld-entity-type">
          {t('ngsiLdPanel.entityType')} <span className="text-destructive">*</span>
        </Label>
        <Select value={data.entityTypeId || ''} onValueChange={handleEntityTypeChange} disabled={isLocked} required>
          <SelectTrigger
            ref={selectTriggerRef}
            id="ngsi-ld-entity-type"
            aria-invalid={!data.entityTypeId}
            aria-required
          >
            <SelectValue placeholder={t('ngsiLdPanel.entityTypeSelectPlaceholder')} />
          </SelectTrigger>
          <SelectContent>
            {entityTypes.map(entityType => (
              <SelectItem key={entityType.id} value={entityType.id}>
                <span className="font-mono">{entityType.entityType}</span>
              </SelectItem>
            ))}
            {canCreateEntityType && (
              <>
                {entityTypes.length > 0 && <SelectSeparator />}
                <SelectItem value={CREATE_ENTITY_TYPE_OPTION}>{t('ngsiLdPanel.createEntityType')}</SelectItem>
              </>
            )}
          </SelectContent>
        </Select>
      </div>

      {selectedEntityType && (
        <>
          <EntityMetadata
            title={t('geoPersistencePanel.details')}
            items={[
              { label: t('geoPersistencePanel.dataStructureName'), value: dataStructureName },
              { label: t('geoPersistencePanel.versionNumber'), value: versionNumber },
              {
                label: t('geoPersistencePanel.status'),
                value: dataStructureVersionStatus ? <StatusBadge status={dataStructureVersionStatus} /> : undefined,
              },
            ]}
          />
          {dataStructureVersion && (
            <Button variant="outline" size="sm" asChild>
              <a
                href={getDatastructureVersionHref(dataStructureVersion.dataStructureId, dataStructureVersion.id)}
                target="_blank"
                rel="noopener noreferrer"
              >
                {tDataStructurePicker('open')}
              </a>
            </Button>
          )}
        </>
      )}

      {isStorageModalOpen && storage && (
        <DataStorageModal
          datasetId={datasetId}
          dataSinkType={DATASINK_TYPES.NGSI_LD}
          dataSink={storage}
          isNewEntityTypeAppended
          onClose={() => setIsStorageModalOpen(false)}
          onCloseAutoFocus={handleModalCloseAutoFocus}
        />
      )}
    </div>
  )
}
