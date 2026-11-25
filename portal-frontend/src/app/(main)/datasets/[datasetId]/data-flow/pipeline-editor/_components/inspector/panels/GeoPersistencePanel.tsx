'use client'

/**
 * GeoPersistencePanel Component
 *
 * Inspector panel for Geo Persistence storage nodes.
 * Allows configuring a table name and importing a data structure version.
 *
 */

import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useState } from 'react'

import {
  DataModelImportModal,
  type SelectedDatastructureVersion,
} from '@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal'
import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useActivePipeline } from '../../../_hooks/use-active-pipeline'
import { parseCompositeKey, useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import { isValidTableName, MAX_TABLE_NAME_LENGTH } from '../../../_services/dataSinkNameService'
import type { GeoPersistenceNodeData } from '../../../_types/nodes'
import { EntityMetadata } from '../components/EntityMetadata'

interface GeoPersistencePanelProps {
  data: GeoPersistenceNodeData
  onUpdate: (data: Partial<GeoPersistenceNodeData>) => void
  isLocked: boolean
}

export const GeoPersistencePanel: React.FC<GeoPersistencePanelProps> = ({ data, onUpdate, isLocked }) => {
  const t = useTranslations('pipelineEditor')
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const { selectedNode, pipelineUsingTableName, getSinkLocks } = useActivePipeline()
  const [isImportModalOpen, setIsImportModalOpen] = useState(false)

  const { provisioned: isProvisioned, inUseByLayer: isUsedByLayer } = getSinkLocks(data.entityId)

  const conflictingPipeline = selectedNode ? pipelineUsingTableName(selectedNode.id, data.tableName) : null
  const hasInvalidCharacters = data.tableName !== '' && !isValidTableName(data.tableName)

  const dataStructureVersionKey = data.dataStructureVersionId ? parseCompositeKey(data.dataStructureVersionId) : null
  const {
    name: dataStructureName,
    versionNumber,
    status: dataStructureVersionStatus,
  } = useDatastructureVersionInfo(data.dataStructureVersionId)

  const handleTableNameChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const tableName = e.target.value
      onUpdate({
        tableName,
        configured: isValidTableName(tableName) && !!data.dataStructureVersionId,
      })
    },
    [data.dataStructureVersionId, onUpdate],
  )

  const handleSelectVersion = useCallback(
    (selection: Record<string, boolean>, selectedVersion?: SelectedDatastructureVersion) => {
      const selectedKey = Object.keys(selection).find(key => selection[key])
      if (selectedKey && parseCompositeKey(selectedKey) && selectedVersion) {
        onUpdate({
          dataStructureVersionId: selectedKey,
          dataStructureUrn: selectedVersion.modelUrn,
          configured: isValidTableName(data.tableName),
        })
      }
      setIsImportModalOpen(false)
    },
    [data.tableName, onUpdate],
  )

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <Label htmlFor="tableName">{t('geoPersistencePanel.tableName')}</Label>
        <Input
          id="tableName"
          value={data.tableName}
          onChange={handleTableNameChange}
          placeholder={t('geoPersistencePanel.tableNamePlaceholder')}
          maxLength={MAX_TABLE_NAME_LENGTH}
          disabled={isLocked}
          aria-invalid={hasInvalidCharacters || conflictingPipeline !== null}
        />
        {hasInvalidCharacters && (
          <p className="text-xs text-destructive">{t('geoPersistencePanel.tableNameInvalid')}</p>
        )}
        {!hasInvalidCharacters && conflictingPipeline !== null && (
          <p className="text-xs text-destructive">
            {t('validation.messages.duplicateTableName', {
              tableName: data.tableName.trim(),
              pipeline: conflictingPipeline,
            })}
          </p>
        )}
      </div>

      {!isProvisioned && (
        <div className="space-y-2">
          <Label>{t('geoPersistencePanel.dataStructureVersion')}</Label>
          <Button
            variant="outline"
            size="sm"
            disabled={isUsedByLayer || isLocked}
            onClick={() => setIsImportModalOpen(true)}
          >
            {data.dataStructureVersionId
              ? t('geoPersistencePanel.changeDataStructure')
              : t('geoPersistencePanel.importDataStructure')}
          </Button>
        </div>
      )}

      {data.dataStructureVersionId && (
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
          {canReadDatastructures && dataStructureVersionKey && (
            <Button
              variant="outline"
              size="sm"
              onClick={() =>
                window.open(
                  getDatastructureVersionHref(
                    dataStructureVersionKey.datastructureId,
                    dataStructureVersionKey.versionId,
                  ),
                  '_blank',
                )
              }
            >
              {t('dataSourcePanel.showDataStructure')}
            </Button>
          )}
        </>
      )}

      {canReadDatastructures && (
        <DataModelImportModal
          open={isImportModalOpen}
          onOpenChange={setIsImportModalOpen}
          selectedVersion={data.dataStructureVersionId ?? null}
          datasourceTitle={data.tableName || t('geoPersistencePanel.title')}
          onSelectVersion={handleSelectVersion}
        />
      )}
    </div>
  )
}
