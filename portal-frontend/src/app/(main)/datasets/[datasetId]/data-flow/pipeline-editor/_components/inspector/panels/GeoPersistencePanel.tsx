'use client'

/**
 * GeoPersistencePanel Component
 *
 * Inspector panel for Geo Persistence (PostGIS) storage nodes. The node writes into one table of the
 * Dataset's Geospatial Data storage; this panel picks that table. The table's data structure is shown
 * read-only — it is a property of the storage table, not of the node.
 */

import { useTranslations } from 'next-intl'
import { useCallback } from 'react'

import { DataStorageModal } from '@/app/(main)/datasets/[datasetId]/components/data-storage/DataStorageModal'
import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectSeparator, SelectTrigger, SelectValue } from '@/components/ui/select'
import { DATASINK_TYPES } from '@/types/datasinks'
import { activeTablesOf, tableOfId } from '@/utils/dataStorages'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useDatasetStorages } from '../../../_hooks/use-dataset-storages'
import { useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import { useStorageModalFromSelect } from '../../../_hooks/use-storage-modal-from-select'
import type { GeoPersistenceNodeData } from '../../../_types/nodes'
import { ConfigurationStatusBadge } from '../components/ConfigurationStatusBadge'
import { EntityMetadata } from '../components/EntityMetadata'

const CREATE_TABLE_OPTION = '__createTable__'

interface GeoPersistencePanelProps {
  data: GeoPersistenceNodeData
  onUpdate: (data: Partial<GeoPersistenceNodeData>) => void
  isLocked: boolean
}

export const GeoPersistencePanel: React.FC<GeoPersistencePanelProps> = ({ data, onUpdate, isLocked }) => {
  const t = useTranslations('pipelineEditor')
  const tDataStructurePicker = useTranslations('dataStructurePicker')
  const { activeDataSinkOfType } = useDatasetStorages()

  const storage = activeDataSinkOfType(DATASINK_TYPES.POSTGIS)
  const {
    datasetId,
    canAddToStorage: canCreateTable,
    isStorageModalOpen,
    openStorageModal,
    closeStorageModal,
    selectTriggerRef,
    handleModalCloseAutoFocus,
  } = useStorageModalFromSelect({ hasStorage: !!storage, isLocked })
  const tables = activeTablesOf(storage)
  const selectedTable = data.tableId ? tableOfId(storage, data.tableId) : undefined
  const dataStructureVersion = selectedTable?.dataStructureVersion
  const compositeKey = dataStructureVersion
    ? `${dataStructureVersion.dataStructureId}/${dataStructureVersion.id}`
    : undefined

  const {
    name: dataStructureName,
    versionNumber,
    status: dataStructureVersionStatus,
  } = useDatastructureVersionInfo(compositeKey)

  const handleTableChange = useCallback(
    (value: string) => {
      if (value === CREATE_TABLE_OPTION) {
        openStorageModal()
        return
      }
      onUpdate({ tableId: value, configured: true })
    },
    [onUpdate, openStorageModal],
  )

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <div className="flex items-center justify-between gap-2">
          <Label htmlFor="geo-table">
            {t('geoPersistencePanel.table')} <span className="text-destructive">*</span>
          </Label>
          <ConfigurationStatusBadge isConfigured={!!data.configured} />
        </div>
        <Select value={data.tableId || ''} onValueChange={handleTableChange} disabled={isLocked} required>
          <SelectTrigger ref={selectTriggerRef} id="geo-table" aria-invalid={!data.tableId} aria-required>
            <SelectValue placeholder={t('geoPersistencePanel.tablePlaceholder')} />
          </SelectTrigger>
          <SelectContent>
            {tables.map(table => (
              <SelectItem key={table.id} value={table.id}>
                <span className="font-mono">{table.name}</span>
              </SelectItem>
            ))}
            {canCreateTable && (
              <>
                {tables.length > 0 && <SelectSeparator />}
                <SelectItem value={CREATE_TABLE_OPTION}>{t('geoPersistencePanel.createTable')}</SelectItem>
              </>
            )}
          </SelectContent>
        </Select>
        <p className="text-xs text-muted-foreground">{t('geoPersistencePanel.tableHint')}</p>
      </div>

      {selectedTable && (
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
          dataSinkType={DATASINK_TYPES.POSTGIS}
          dataSink={storage}
          isNewTableAppended
          onClose={closeStorageModal}
          onCloseAutoFocus={handleModalCloseAutoFocus}
        />
      )}
    </div>
  )
}
