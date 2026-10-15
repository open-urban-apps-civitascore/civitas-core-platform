'use client'

/**
 * NgsiLdPanel Component
 *
 * Inspector panel for NGSI-LD storage nodes. Configures the data structure version that describes
 * the entities, the NGSI-LD entity type and the notification allowlist of client subscriptions.
 *
 */

import { X } from 'lucide-react'
import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useRef, useState } from 'react'

import {
  DataModelImportModal,
  type SelectedDatastructureVersion,
} from '@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { cn } from '@/lib/utils'

import { useActivePipeline } from '../../../_hooks/use-active-pipeline'
import { parseCompositeKey, useDatastructureVersionInfo } from '../../../_hooks/use-datastructure-version-info'
import {
  isNgsiLdNodeConfigured,
  isValidNgsiLdEntityType,
  isValidNotificationAllowlistPattern,
  MAX_NGSI_LD_ENTITY_TYPE_LENGTH,
  MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH,
  MAX_NOTIFICATION_ALLOWLIST_PATTERNS,
  notificationAllowlistPatternProblem,
  toNgsiLdEntityType,
} from '../../../_services/ngsiLdService'
import type { NgsiLdNodeData } from '../../../_types/nodes'
import { EntityMetadata } from '../components/EntityMetadata'

interface NgsiLdPanelProps {
  data: NgsiLdNodeData
  onUpdate: (data: Partial<NgsiLdNodeData>) => void
}

export const NgsiLdPanel: React.FC<NgsiLdPanelProps> = ({ data, onUpdate }) => {
  const t = useTranslations('pipelineEditor')
  const tStatus = useTranslations('common.status')
  const { datasetId } = useParams<{ datasetId: string }>()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const { selectedNode, pipelineUsingNgsiLdEntityType, ngsiLdStorageToShare, pipelinesSharingNgsiLdStorage } =
    useActivePipeline()
  const [isImportModalOpen, setIsImportModalOpen] = useState(false)
  const [newPattern, setNewPattern] = useState('')
  // The version whose data structure name becomes the default entity type once it is loaded.
  const versionAwaitingDefaultType = useRef<string | null>(null)

  const entityType = data.ngsiLdEntityType ?? ''
  const allowlist = data.notificationAllowlist ?? []
  const hasInvalidEntityType = entityType !== '' && !isValidNgsiLdEntityType(entityType)
  const conflictingPipeline =
    selectedNode && !hasInvalidEntityType
      ? pipelineUsingNgsiLdEntityType(selectedNode.id, entityType, data.entityId)
      : null
  // Several pipelines can write into one NGSI-LD Data storage (decision E10).
  const storageToShare = selectedNode && !hasInvalidEntityType ? ngsiLdStorageToShare(selectedNode.id) : null
  const sharingPipelines = pipelinesSharingNgsiLdStorage(data.entityId)
  const trimmedPattern = newPattern.trim()
  const newPatternProblem = trimmedPattern === '' ? null : notificationAllowlistPatternProblem(trimmedPattern)
  const hasInvalidNewPattern = newPatternProblem !== null
  const isAllowlistFull = allowlist.length >= MAX_NOTIFICATION_ALLOWLIST_PATTERNS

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

  const handleAddPattern = () => {
    if (trimmedPattern === '' || hasInvalidNewPattern || isAllowlistFull || allowlist.includes(trimmedPattern)) return
    update({ notificationAllowlist: [...allowlist, trimmedPattern] })
    setNewPattern('')
  }

  const handleRemovePattern = (pattern: string) => {
    update({ notificationAllowlist: allowlist.filter(entry => entry !== pattern) })
  }

  return (
    <div className="space-y-4 p-4">
      <div className="space-y-2">
        <Label>{t('ngsiLdPanel.dataStructureVersion')}</Label>
        <Button variant="outline" size="sm" className="w-full" onClick={() => setIsImportModalOpen(true)}>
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
          aria-invalid={hasInvalidEntityType || conflictingPipeline !== null}
        />
        {hasInvalidEntityType && <p className="text-xs text-destructive">{t('ngsiLdPanel.entityTypeInvalid')}</p>}
        {conflictingPipeline !== null && (
          <p className="text-xs text-destructive">
            {t('validation.messages.duplicateNgsiLdEntityType', { entityType, pipeline: conflictingPipeline })}
          </p>
        )}
        {storageToShare !== null && (
          <div className="space-y-2">
            <p className="text-xs text-muted-foreground">
              {t('ngsiLdPanel.shareStorageHint', { pipeline: storageToShare.pipelineName })}
            </p>
            <Button type="button" variant="outline" size="sm" onClick={() => onUpdate(storageToShare.fields)}>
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

      <div className="space-y-2">
        <Label htmlFor="ngsiLdAllowlistPattern">{t('ngsiLdPanel.allowlist')}</Label>
        <p className="text-xs text-muted-foreground">{t('ngsiLdPanel.allowlistHint')}</p>
        {allowlist.length > 0 && (
          <ul className="space-y-1" data-testid="ngsiLdAllowlist">
            {allowlist.map(pattern => (
              <li key={pattern} className="flex items-center gap-2 text-sm">
                <span
                  className={cn(
                    'flex-1 break-all',
                    !isValidNotificationAllowlistPattern(pattern) && 'text-destructive',
                  )}
                >
                  {pattern}
                </span>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7 shrink-0"
                  aria-label={t('ngsiLdPanel.removePattern', { pattern })}
                  onClick={() => handleRemovePattern(pattern)}
                >
                  <X className="h-4 w-4" />
                </Button>
              </li>
            ))}
          </ul>
        )}
        <div className="flex gap-2">
          <Input
            id="ngsiLdAllowlistPattern"
            value={newPattern}
            onChange={e => setNewPattern(e.target.value)}
            onKeyDown={e => {
              if (e.key === 'Enter') {
                e.preventDefault()
                handleAddPattern()
              }
            }}
            placeholder="https://*.example.org/"
            maxLength={MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH}
            aria-invalid={hasInvalidNewPattern}
          />
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={handleAddPattern}
            disabled={trimmedPattern === '' || hasInvalidNewPattern || isAllowlistFull}
          >
            {t('ngsiLdPanel.addPattern')}
          </Button>
        </div>
        {newPatternProblem !== null && (
          <p className="text-xs text-destructive">{t(`ngsiLdPanel.allowlistProblems.${newPatternProblem}`)}</p>
        )}
        {isAllowlistFull && (
          <p className="text-xs text-muted-foreground">
            {t('ngsiLdPanel.allowlistFull', { max: MAX_NOTIFICATION_ALLOWLIST_PATTERNS })}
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
