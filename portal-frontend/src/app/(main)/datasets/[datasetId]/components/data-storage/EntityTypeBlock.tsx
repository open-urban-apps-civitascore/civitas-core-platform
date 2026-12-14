'use client'

import { ChevronRight, X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useEffect, useId, useRef, useState } from 'react'
import type { UseFormReturn } from 'react-hook-form'

import { rootClassNameOf } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_components/mapping-editor/schema/modelAdapter'
import {
  parseCompositeKey,
  useDatastructureVersionInfo,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import {
  DataModelImportModal,
  type SelectedDatastructureVersion,
} from '@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import { FormControl, FormField, FormItem, FormLabel, FormMessage } from '@/components/ui/form'
import { cn } from '@/lib/utils'
import type { DataStorageFormValues } from '@/types/datasinks'
import { isValidNgsiLdEntityType, MAX_NGSI_LD_ENTITY_TYPE_LENGTH } from '@/utils/ngsiLdEntityTypes'

interface EntityTypeBlockProps {
  form: UseFormReturn<DataStorageFormValues>
  index: number
  isSaved: boolean
  isDisabled: boolean
  storageTitle: string
  onRemove?: () => void
}

const FORM_ITEM_PROPS = { className: 'flex flex-col gap-2' }

export const EntityTypeBlock = (props: EntityTypeBlockProps) => {
  const { form, index, isSaved, isDisabled, storageTitle, onRemove } = props
  const labelId = useId()
  const valueId = useId()
  const t = useTranslations('dataStorages.modal')
  const tPicker = useTranslations('dataStructurePicker')
  const [isPickerOpen, setIsPickerOpen] = useState(false)
  const keyPath = `entityTypes.${index}.dataStructureVersionKey` as const
  const namePath = `entityTypes.${index}.entityType` as const
  const dataStructureVersionKey = form.watch(keyPath)
  const isLocked = isSaved || isDisabled

  const { name: dataStructureName, versionNumber } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)

  // The version whose root class name becomes the name suggestion once its model is loaded.
  const [versionAwaitingSuggestion, setVersionAwaitingSuggestion] = useState<string | null>(null)
  const lastSuggestion = useRef('')
  const awaitedVersion = versionAwaitingSuggestion ? parseCompositeKey(versionAwaitingSuggestion) : null
  const { data: awaitedVersionData } = useGetDatastructureVersion({
    datastructureId: awaitedVersion?.datastructureId ?? '',
    versionId: awaitedVersion?.versionId ?? '',
    isEnabled: awaitedVersion !== null,
  })

  useEffect(() => {
    const model = awaitedVersionData?.data.model
    if (!model || awaitedVersionData.data.id !== awaitedVersion?.versionId) return
    setVersionAwaitingSuggestion(null)
    const rootClassName = rootClassNameOf(model)
    const suggestion = rootClassName && isValidNgsiLdEntityType(rootClassName) ? rootClassName : ''
    const currentName = form.getValues(namePath)
    if (currentName !== '' && currentName !== lastSuggestion.current) return
    lastSuggestion.current = suggestion
    if (currentName !== suggestion) form.setValue(namePath, suggestion, { shouldValidate: true, shouldDirty: true })
  }, [awaitedVersionData, awaitedVersion?.versionId, form, namePath])

  const handleSelectVersion = (selection: Record<string, boolean>, selectedVersion?: SelectedDatastructureVersion) => {
    const selectedKey = Object.keys(selection).find(key => selection[key])
    if (selectedKey && parseCompositeKey(selectedKey) && selectedVersion) {
      form.setValue(keyPath, selectedKey, { shouldValidate: true, shouldDirty: true })
      form.setValue(`entityTypes.${index}.element`, selectedVersion.modelUrn, { shouldDirty: true })
      setVersionAwaitingSuggestion(selectedKey)
    }
    setIsPickerOpen(false)
  }

  const dataStructureLabel = dataStructureName
    ? versionNumber
      ? tPicker('selected', { name: dataStructureName, version: versionNumber })
      : dataStructureName
    : undefined

  return (
    <div
      className="relative flex flex-col gap-4 rounded-md border bg-muted/30 p-4"
      data-testid={`entityTypeBlock-${index}`}
    >
      {onRemove && (
        <Button
          type="button"
          variant="ghost"
          size="icon"
          className="absolute top-2 right-2 h-7 w-7"
          aria-label={t('removeEntityType')}
          disabled={isDisabled}
          onClick={onRemove}
        >
          <X className="h-4 w-4" />
        </Button>
      )}

      <FormField
        control={form.control}
        name={keyPath}
        render={({ field }) => (
          <FormItem className="flex flex-col gap-2">
            <FormLabel id={labelId}>
              {tPicker('label')}
              {!isSaved && <span className="ml-1 text-red-500">*</span>}
            </FormLabel>
            <FormControl>
              <Button
                ref={field.ref}
                type="button"
                variant="outline"
                aria-labelledby={`${labelId} ${valueId}`}
                className={cn('justify-between', !dataStructureVersionKey && 'border-dashed')}
                disabled={isLocked}
                onClick={() => setIsPickerOpen(true)}
              >
                <span id={valueId} className="truncate">
                  {dataStructureLabel ?? (isSaved ? '—' : tPicker('select'))}
                </span>
                {!isSaved && (
                  <span className="flex items-center gap-1 text-muted-foreground">
                    {dataStructureVersionKey && tPicker('change')}
                    <ChevronRight className="h-4 w-4" />
                  </span>
                )}
              </Button>
            </FormControl>
            <FormMessage />
          </FormItem>
        )}
      />

      <TextField
        form={form}
        name={namePath}
        label={t('entityTypeName')}
        placeholder={t('entityTypeNamePlaceholder')}
        maxLength={MAX_NGSI_LD_ENTITY_TYPE_LENGTH}
        formItemProps={FORM_ITEM_PROPS}
        inputClassName="font-mono"
        disabled={isLocked}
        required={!isSaved}
      />

      {!isSaved && (
        <DataModelImportModal
          open={isPickerOpen}
          onOpenChange={setIsPickerOpen}
          selectedVersion={dataStructureVersionKey || null}
          datasourceTitle={storageTitle}
          onSelectVersion={handleSelectVersion}
          title={tPicker('select')}
          confirmButtonTitle={tPicker('apply')}
        />
      )}
    </div>
  )
}
