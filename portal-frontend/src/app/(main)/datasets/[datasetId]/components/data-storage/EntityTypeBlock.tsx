'use client'

import { useTranslations } from 'next-intl'
import { useEffect, useRef, useState } from 'react'
import type { UseFormReturn } from 'react-hook-form'

import { rootClassNameOf } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_components/mapping-editor/schema/modelAdapter'
import {
  parseCompositeKey,
  useDatastructureVersionInfo,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { TextField } from '@/components/form/fields/TextField'
import type { DataStorageFormValues } from '@/types/datasinks'
import { isValidNgsiLdEntityType, MAX_NGSI_LD_ENTITY_TYPE_LENGTH } from '@/utils/ngsiLdEntityTypes'

import { BLOCK_FORM_ITEM_CLASS_NAME, LOCKED_INPUT_CLASS_NAME } from './blockLayout'
import { DataStructureField } from './DataStructureField'
import { StorageBlockHeader } from './StorageBlockHeader'

interface EntityTypeBlockProps {
  form: UseFormReturn<DataStorageFormValues>
  index: number
  isSaved: boolean
  pipelineNames: string[]
  isDisabled: boolean
  storageTitle: string
  onRemove?: () => void
}

export const EntityTypeBlock = (props: EntityTypeBlockProps) => {
  const { form, index, isSaved, pipelineNames, isDisabled, storageTitle, onRemove } = props
  const t = useTranslations('dataStorages.modal')
  const namePath = `entityTypes.${index}.entityType` as const
  const dataStructureVersionKey = form.watch(`entityTypes.${index}.dataStructureVersionKey`)
  const { name: dataStructureName } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)
  const usage = pipelineNames.length > 0 ? { pipelineNames, hints: [] } : undefined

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
      <StorageBlockHeader
        title={dataStructureName ?? t('entityTypeBlockTitle')}
        usage={usage}
        menuLabel={t('entityTypeActions', { number: index + 1 })}
        isDisabled={isDisabled}
        onRemove={onRemove}
      />

      <DataStructureField
        form={form}
        blockPath={`entityTypes.${index}`}
        isLocked={isSaved}
        isDisabled={isDisabled}
        storageTitle={storageTitle}
        formItemClassName={BLOCK_FORM_ITEM_CLASS_NAME}
        onSelect={setVersionAwaitingSuggestion}
      />

      <TextField
        form={form}
        name={namePath}
        label={t('entityTypeName')}
        placeholder={t('entityTypeNamePlaceholder')}
        maxLength={MAX_NGSI_LD_ENTITY_TYPE_LENGTH}
        formItemProps={{ className: BLOCK_FORM_ITEM_CLASS_NAME }}
        inputClassName={`${LOCKED_INPUT_CLASS_NAME} font-mono`}
        disabled={isSaved || isDisabled}
        required={!isSaved}
      />
    </div>
  )
}
