'use client'

import { Check } from 'lucide-react'
import { useTranslations } from 'next-intl'
import type { UseFormReturn } from 'react-hook-form'

import { useDatastructureVersionInfo } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { TextField } from '@/components/form/fields/TextField'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'
import {
  DATASINK_STATUS,
  type DataSinkTable,
  type DataStorageFormValues,
  isValidMainTableName,
  MAX_MAIN_TABLE_NAME_LENGTH,
} from '@/types/datasinks'

import {
  BLOCK_FORM_ITEM_CLASS_NAME,
  LOCKED_INPUT_CLASS_NAME,
  NEW_BLOCK_CLASS_NAME,
  SAVED_BLOCK_CLASS_NAME,
} from './blockLayout'
import { DataStructureField } from './DataStructureField'
import { StorageBlockHeader } from './StorageBlockHeader'
import { TablePreview } from './TablePreview'
import type { StorageUsage } from './UsageIndicator'

interface GeoTableBlockProps {
  form: UseFormReturn<DataStorageFormValues>
  index: number
  savedTable?: DataSinkTable
  pipelineNames: string[]
  isDisabled: boolean
  isRemoveBlocked: boolean
  isUsageLoading: boolean
  canPickDataStructure: boolean
  storageTitle: string
  onRemove?: (trigger: HTMLButtonElement) => void
}

export const GeoTableBlock = (props: GeoTableBlockProps) => {
  const {
    form,
    index,
    savedTable,
    pipelineNames,
    isDisabled,
    isRemoveBlocked,
    isUsageLoading,
    canPickDataStructure,
    storageTitle,
    onRemove,
  } = props
  const t = useTranslations('dataStorages')
  const dataStructureVersionKey = form.watch(`tables.${index}.dataStructureVersionKey`)
  const mainTableName = form.watch(`tables.${index}.name`).trim()
  const { name: dataStructureName } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)

  const isProvisioned = savedTable?.status === DATASINK_STATUS.PROVISIONED
  const isUsedByLayer = savedTable?.inUseByLayer ?? false
  const isUsed = pipelineNames.length > 0 || isUsedByLayer
  const isDataStructureLocked =
    !canPickDataStructure || (!!savedTable?.element && (isProvisioned || isUsed || isUsageLoading))
  const usageHints = [
    ...(pipelineNames.length > 0 ? [t('modal.tableInUseHint')] : []),
    ...(isUsedByLayer ? [t('modal.inUseByLayerHint')] : []),
  ]
  const usage: StorageUsage | undefined = isUsed ? { pipelineNames, hints: usageHints } : undefined

  return (
    <div
      className={cn(
        'relative flex flex-col gap-4 rounded-md border p-4',
        savedTable ? SAVED_BLOCK_CLASS_NAME : NEW_BLOCK_CLASS_NAME,
      )}
      data-testid={`geoTableBlock-${index}`}
    >
      <StorageBlockHeader
        title={dataStructureName ?? savedTable?.name ?? t('modal.newTableTitle')}
        badges={
          isProvisioned && (
            <Badge variant="secondary" className="gap-1">
              <Check className="h-3 w-3" />
              {t('status.PROVISIONED')}
            </Badge>
          )
        }
        usage={usage}
        menuLabel={t('modal.tableActions', { number: index + 1 })}
        removeLabel={t('modal.removeTable', { number: index + 1 })}
        isRemoveInMenu={!!savedTable}
        isDisabled={isDisabled}
        isRemoveBlocked={isRemoveBlocked}
        onRemove={onRemove}
      />
      {isProvisioned && <p className="text-sm text-muted-foreground">{t('modal.provisionedHint')}</p>}

      <DataStructureField
        form={form}
        blockPath={`tables.${index}`}
        isLocked={isDataStructureLocked}
        isDisabled={isDisabled}
        storageTitle={storageTitle}
        formItemClassName={BLOCK_FORM_ITEM_CLASS_NAME}
      />

      <TextField
        form={form}
        name={`tables.${index}.name`}
        label={t('modal.mainTableName')}
        placeholder={t('modal.mainTableNamePlaceholder')}
        hint={t('modal.mainTableNameHint')}
        isHintBelowInput
        maxLength={MAX_MAIN_TABLE_NAME_LENGTH}
        hasCharacterCount
        formItemProps={{ className: BLOCK_FORM_ITEM_CLASS_NAME }}
        inputClassName={`${LOCKED_INPUT_CLASS_NAME} font-mono`}
        disabled={isProvisioned || isDisabled}
        required={!isProvisioned}
      />

      <p className="text-sm text-muted-foreground">{t('modal.tablesHint')}</p>

      {isProvisioned && <TablePreview mainTableName={mainTableName} isProvisioned />}
      {!isProvisioned && isValidMainTableName(mainTableName) && <TablePreview mainTableName={mainTableName} />}
    </div>
  )
}
