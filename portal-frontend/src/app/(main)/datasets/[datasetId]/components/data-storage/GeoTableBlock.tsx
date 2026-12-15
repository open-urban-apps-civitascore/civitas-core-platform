'use client'

import { X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import type { UseFormReturn } from 'react-hook-form'

import { useDatastructureVersionInfo } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import { type DataStorageFormValues, isValidMainTableName, MAX_MAIN_TABLE_NAME_LENGTH } from '@/types/datasinks'

import { DataStructureField } from './DataStructureField'
import { TablePreview } from './TablePreview'

interface GeoTableBlockProps {
  form: UseFormReturn<DataStorageFormValues>
  index: number
  isSaved: boolean
  isDataStructureSaved: boolean
  isDisabled: boolean
  storageTitle: string
  onRemove?: () => void
}

const FORM_ITEM_CLASS_NAME = 'grid grid-cols-[10rem_minmax(0,1fr)] items-baseline gap-x-4 gap-y-2'

export const GeoTableBlock = (props: GeoTableBlockProps) => {
  const { form, index, isSaved, isDataStructureSaved, isDisabled, storageTitle, onRemove } = props
  const t = useTranslations('dataStorages.modal')
  const dataStructureVersionKey = form.watch(`tables.${index}.dataStructureVersionKey`)
  const mainTableName = form.watch(`tables.${index}.name`).trim()
  const { name: dataStructureName } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)

  return (
    <div
      className="relative flex flex-col gap-4 rounded-md border border-primary/30 bg-primary/5 p-4"
      data-testid={`geoTableBlock-${index}`}
    >
      <div className="flex items-start justify-between gap-2">
        <h4 className="text-sm font-semibold">{dataStructureName ?? t('tableBlockTitle')}</h4>
        {onRemove && (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            className="h-7 w-7"
            aria-label={t('removeTable', { number: index + 1 })}
            disabled={isDisabled}
            onClick={onRemove}
          >
            <X className="h-4 w-4" />
          </Button>
        )}
      </div>

      <DataStructureField
        form={form}
        blockPath={`tables.${index}`}
        isSaved={isDataStructureSaved}
        isDisabled={isDisabled}
        storageTitle={storageTitle}
        formItemClassName={FORM_ITEM_CLASS_NAME}
      />

      <TextField
        form={form}
        name={`tables.${index}.name`}
        label={t('mainTableName')}
        placeholder={t('mainTableNamePlaceholder')}
        hint={t('mainTableNameHint')}
        isHintBelowInput
        maxLength={MAX_MAIN_TABLE_NAME_LENGTH}
        hasCharacterCount
        formItemProps={{ className: FORM_ITEM_CLASS_NAME }}
        inputClassName="bg-background font-mono"
        disabled={isSaved || isDisabled}
        required={!isSaved}
      />

      <p className="text-sm text-muted-foreground">{t('tablesHint')}</p>

      {isValidMainTableName(mainTableName) && <TablePreview mainTableName={mainTableName} />}
    </div>
  )
}
