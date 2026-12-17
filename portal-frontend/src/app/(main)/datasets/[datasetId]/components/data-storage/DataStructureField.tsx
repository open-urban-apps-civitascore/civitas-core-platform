'use client'

import { ChevronRight } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId, useState } from 'react'
import type { UseFormReturn } from 'react-hook-form'

import {
  parseCompositeKey,
  useDatastructureVersionInfo,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import {
  DataModelImportModal,
  type SelectedDatastructureVersion,
} from '@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal'
import { Button } from '@/components/ui/button'
import { FormControl, FormField, FormItem, FormLabel, FormMessage } from '@/components/ui/form'
import { cn } from '@/lib/utils'
import type { DataStorageFormValues } from '@/types/datasinks'

type BlockPath = `entityTypes.${number}` | `tables.${number}`

interface DataStructureFieldProps {
  form: UseFormReturn<DataStorageFormValues>
  blockPath: BlockPath
  isLocked: boolean
  isDisabled: boolean
  storageTitle: string
  formItemClassName?: string
  onSelect?: (dataStructureVersionKey: string) => void
}

export const DataStructureField = (props: DataStructureFieldProps) => {
  const { form, blockPath, isLocked, isDisabled, storageTitle, formItemClassName, onSelect } = props
  const tPicker = useTranslations('dataStructurePicker')
  const labelId = useId()
  const valueId = useId()
  const [isPickerOpen, setIsPickerOpen] = useState(false)
  const keyPath = `${blockPath}.dataStructureVersionKey` as const
  const dataStructureVersionKey = form.watch(keyPath)

  const { name, versionNumber } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)
  const label = name && (
    <>
      {name}
      {versionNumber && (
        <span className="text-muted-foreground"> {tPicker('versionSuffix', { version: versionNumber })}</span>
      )}
    </>
  )

  const handleSelectVersion = (selection: Record<string, boolean>, selectedVersion?: SelectedDatastructureVersion) => {
    const selectedKey = Object.keys(selection).find(key => selection[key])
    if (selectedKey && parseCompositeKey(selectedKey) && selectedVersion) {
      form.setValue(keyPath, selectedKey, { shouldValidate: true, shouldDirty: true })
      form.setValue(`${blockPath}.element`, selectedVersion.modelUrn, { shouldDirty: true })
      onSelect?.(selectedKey)
    }
    setIsPickerOpen(false)
  }

  return (
    <>
      <FormField
        control={form.control}
        name={keyPath}
        render={({ field }) => (
          <FormItem className={cn('flex flex-col gap-2', formItemClassName)}>
            <FormLabel id={labelId}>
              {tPicker('label')}
              {!isLocked && <span className="ml-1 text-red-500">*</span>}
            </FormLabel>
            <div className="flex flex-col gap-2">
              <FormControl>
                <Button
                  ref={field.ref}
                  type="button"
                  variant="outline"
                  aria-labelledby={`${labelId} ${valueId}`}
                  className={cn(
                    'justify-between disabled:border-input disabled:bg-muted disabled:font-normal disabled:text-muted-foreground disabled:opacity-100',
                    !dataStructureVersionKey && 'border-dashed',
                  )}
                  disabled={isLocked || isDisabled}
                  onClick={() => setIsPickerOpen(true)}
                >
                  <span id={valueId} className="truncate">
                    {label ?? (isLocked ? '—' : tPicker('select'))}
                  </span>
                  {!isLocked && (
                    <span className="flex items-center gap-1 text-muted-foreground">
                      {dataStructureVersionKey && tPicker('change')}
                      <ChevronRight className="h-4 w-4" />
                    </span>
                  )}
                </Button>
              </FormControl>
              <FormMessage />
            </div>
          </FormItem>
        )}
      />
      {!isLocked && (
        <DataModelImportModal
          open={isPickerOpen}
          onOpenChange={setIsPickerOpen}
          selectedVersion={dataStructureVersionKey || null}
          datasourceTitle={storageTitle}
          onSelectVersion={handleSelectVersion}
          title={tPicker('select')}
          confirmButtonTitle={tPicker('apply')}
          isBackShown
        />
      )}
    </>
  )
}
