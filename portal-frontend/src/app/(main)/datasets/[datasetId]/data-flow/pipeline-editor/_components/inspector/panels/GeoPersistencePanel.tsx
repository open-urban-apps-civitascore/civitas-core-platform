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

import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { DATASINK_TYPES } from '@/types/datasinks'
import { activeTablesOf, tableOfId } from '@/utils/dataStorages'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useDatasetStorages } from '../../../_hooks/use-dataset-storages'
import { useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import type { GeoPersistenceNodeData } from '../../../_types/nodes'
import { EntityMetadata } from '../components/EntityMetadata'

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
    (tableId: string) => {
      onUpdate({ tableId, configured: true })
    },
    [onUpdate],
  )

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <Label htmlFor="geo-table">
          {t('geoPersistencePanel.table')} <span className="text-destructive">*</span>
        </Label>
        <Select value={data.tableId || ''} onValueChange={handleTableChange} disabled={isLocked} required>
          <SelectTrigger id="geo-table" aria-invalid={!data.tableId} aria-required>
            <SelectValue placeholder={t('geoPersistencePanel.tablePlaceholder')} />
          </SelectTrigger>
          <SelectContent>
            {tables.map(table => (
              <SelectItem key={table.id} value={table.id}>
                <span className="font-mono">{table.name}</span>
              </SelectItem>
            ))}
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
    </div>
  )
}
