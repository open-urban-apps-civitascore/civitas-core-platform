'use client'

import { X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useEffect, useRef, useState } from 'react'
import type { UseFormReturn } from 'react-hook-form'

import { rootClassNameOf } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_components/mapping-editor/schema/modelAdapter'
import { parseCompositeKey } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import type { DataStorageFormValues } from '@/types/datasinks'
import { isValidNgsiLdEntityType, MAX_NGSI_LD_ENTITY_TYPE_LENGTH } from '@/utils/ngsiLdEntityTypes'

import { DataStructureField } from './DataStructureField'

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
  const t = useTranslations('dataStorages.modal')
  const namePath = `entityTypes.${index}.entityType` as const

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
          aria-label={t('removeEntityType', { number: index + 1 })}
          disabled={isDisabled}
          onClick={onRemove}
        >
          <X className="h-4 w-4" />
        </Button>
      )}

      <DataStructureField
        form={form}
        blockPath={`entityTypes.${index}`}
        isSaved={isSaved}
        isDisabled={isDisabled}
        storageTitle={storageTitle}
        onSelect={setVersionAwaitingSuggestion}
      />

      <TextField
        form={form}
        name={namePath}
        label={t('entityTypeName')}
        placeholder={t('entityTypeNamePlaceholder')}
        maxLength={MAX_NGSI_LD_ENTITY_TYPE_LENGTH}
        formItemProps={FORM_ITEM_PROPS}
        inputClassName="font-mono"
        disabled={isSaved || isDisabled}
        required={!isSaved}
      />
    </div>
  )
}
