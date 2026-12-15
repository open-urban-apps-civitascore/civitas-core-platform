'use client'

import { useTranslations } from 'next-intl'
import { useEffect, useState } from 'react'
import type { UseFormReturn } from 'react-hook-form'

import {
  parseCompositeKey,
  useDatastructureVersionInfo,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_hooks/use-datastructure-version-info'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { rootClassKeyOf } from '@/components/datastructure-editor/services/jsonSchemaImportService'
import { TextField } from '@/components/form/fields/TextField'
import { cn } from '@/lib/utils'
import type { DataStorageFormValues } from '@/types/datasinks'
import { isValidNgsiLdEntityType, MAX_NGSI_LD_ENTITY_TYPE_LENGTH } from '@/utils/ngsiLdEntityTypes'

import {
  BLOCK_FORM_ITEM_CLASS_NAME,
  LOCKED_INPUT_CLASS_NAME,
  NEW_BLOCK_CLASS_NAME,
  SAVED_BLOCK_CLASS_NAME,
} from './blockLayout'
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
  const loadFailedPath = `entityTypes.${index}.isDataStructureLoadFailed` as const
  const dataStructurePath = `entityTypes.${index}.dataStructureVersionKey` as const
  const dataStructureVersionKey = form.watch(dataStructurePath)
  const { name: dataStructureName } = useDatastructureVersionInfo(dataStructureVersionKey || undefined)
  const usage = pipelineNames.length > 0 ? { pipelineNames, hints: [] } : undefined

  // The version whose root class name becomes the entity type once its model is loaded.
  const [versionAwaitingEntityType, setVersionAwaitingEntityType] = useState<string | null>(null)
  const awaitedVersion = versionAwaitingEntityType ? parseCompositeKey(versionAwaitingEntityType) : null
  const {
    data: awaitedVersionData,
    isError: isAwaitedVersionLoadFailed,
    refetch: refetchAwaitedVersion,
  } = useGetDatastructureVersion({
    datastructureId: awaitedVersion?.datastructureId ?? '',
    versionId: awaitedVersion?.versionId ?? '',
    isEnabled: awaitedVersion !== null,
  })

  useEffect(() => {
    const model = awaitedVersionData?.data.model
    if (!model || awaitedVersionData.data.id !== awaitedVersion?.versionId) return
    setVersionAwaitingEntityType(null)
    const rootClassName = rootClassKeyOf(model)
    const entityType = rootClassName && isValidNgsiLdEntityType(rootClassName) ? rootClassName : ''
    form.setValue(loadFailedPath, false)
    form.setValue(namePath, entityType, { shouldDirty: true })
    form.trigger([namePath, dataStructurePath])
  }, [awaitedVersionData, awaitedVersion?.versionId, form, namePath, loadFailedPath, dataStructurePath])

  useEffect(() => {
    if (!isAwaitedVersionLoadFailed) return
    form.setValue(loadFailedPath, true)
    form.trigger(dataStructurePath)
  }, [isAwaitedVersionLoadFailed, form, loadFailedPath, dataStructurePath])

  const handleDataStructureSelect = (dataStructureVersionKey: string) => {
    form.setValue(namePath, '', { shouldDirty: true })
    if (dataStructureVersionKey === versionAwaitingEntityType && isAwaitedVersionLoadFailed) {
      refetchAwaitedVersion()
      return
    }
    form.setValue(loadFailedPath, false)
    setVersionAwaitingEntityType(dataStructureVersionKey)
  }

  return (
    <div
      className={cn(
        'relative flex flex-col gap-4 rounded-md border p-4',
        isSaved ? SAVED_BLOCK_CLASS_NAME : NEW_BLOCK_CLASS_NAME,
      )}
      data-testid={`entityTypeBlock-${index}`}
    >
      <StorageBlockHeader
        title={dataStructureName ?? t('entityTypeBlockTitle')}
        usage={usage}
        menuLabel={t('entityTypeActions', { number: index + 1 })}
        removeLabel={t('removeEntityType', { number: index + 1 })}
        isRemoveInMenu={isSaved}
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
        onSelect={handleDataStructureSelect}
      />

      <TextField
        form={form}
        name={namePath}
        label={t('entityTypeName')}
        placeholder={t('entityTypeNamePlaceholder')}
        maxLength={MAX_NGSI_LD_ENTITY_TYPE_LENGTH}
        formItemProps={{ className: BLOCK_FORM_ITEM_CLASS_NAME }}
        shouldShowPlaceholderWhenDisabled
        inputClassName={`${LOCKED_INPUT_CLASS_NAME} font-mono`}
        disabled
      />

      <p className="text-sm text-muted-foreground">{t('entityTypeDerivedHint')}</p>
    </div>
  )
}
