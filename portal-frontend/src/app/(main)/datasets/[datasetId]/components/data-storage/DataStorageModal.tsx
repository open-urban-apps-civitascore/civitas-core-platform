'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { Database } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId, useRef } from 'react'
import { useFieldArray, useForm } from 'react-hook-form'
import { toast } from 'sonner'

import {
  DATASINKS_QUERY_KEY,
  useCreateDataSink,
  useUpdateDataSink,
} from '@/app/services/api/datasets/datasinks/clientRequests'
import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Form } from '@/components/ui/form'
import type { MessageKey } from '@/i18n/messageKeys'
import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from '@/types/common'
import {
  DataSink,
  DATASINK_TYPES,
  type DataSinkEntityTypeFormData,
  type DataSinkEntityTypeInput,
  DataSinkType,
  dataStorageFormSchemaFor,
  type DataStorageFormValues,
} from '@/types/datasinks'
import {
  isNgsiLdEntityTypeInvalidError,
  isNotDraftError,
  isSagaInFlightError,
  isUniqueConstraintViolationError,
  ngsiLdCoreTermEntityType,
  ngsiLdEntityTypeTaken,
} from '@/utils/errors'

import { EntityTypeBlock } from './EntityTypeBlock'

interface DataStorageModalProps {
  datasetId: string
  dataSinkType: DataSinkType
  dataSink?: DataSink
  isNewEntityTypeAppended?: boolean
  onClose: () => void
  onCloseAutoFocus?: (event: Event) => void
  onCreated?: (dataSink: DataSink) => void
}

const FORM_ITEM_PROPS = { className: 'flex flex-col gap-2' }

const emptyEntityType = (): DataSinkEntityTypeFormData => ({ dataStructureVersionKey: '', element: '', entityType: '' })

const savedEntityTypesOf = (dataSink: DataSink): DataSinkEntityTypeFormData[] =>
  dataSink.configuration.entityTypes.map(({ id, entityType, element, dataStructureVersion }) => ({
    id,
    entityType,
    element,
    dataStructureVersionKey: dataStructureVersion
      ? `${dataStructureVersion.dataStructureId}/${dataStructureVersion.id}`
      : '',
  }))

const initialEntityTypes = (
  dataSinkType: DataSinkType,
  dataSink: DataSink | undefined,
  isNewEntityTypeAppended: boolean,
): DataSinkEntityTypeFormData[] => {
  if (dataSinkType !== DATASINK_TYPES.NGSI_LD) return []
  const saved = dataSink ? savedEntityTypesOf(dataSink) : []
  return saved.length === 0 || isNewEntityTypeAppended ? [...saved, emptyEntityType()] : saved
}

const toEntityTypeInputs = (entityTypes: DataSinkEntityTypeFormData[]): DataSinkEntityTypeInput[] =>
  entityTypes.map(({ id, entityType, element }) => (id ? { id, entityType, element } : { entityType, element }))

export const DataStorageModal = (props: DataStorageModalProps) => {
  const {
    datasetId,
    dataSinkType,
    dataSink,
    isNewEntityTypeAppended = false,
    onClose,
    onCloseAutoFocus,
    onCreated,
  } = props
  const t = useTranslations('dataStorages')
  const tMessages = useTranslations()
  const tPipelineHeader = useTranslations('pipelineEditor.header')
  const tActions = useTranslations('common.actions')
  const formId = useId()
  const queryClient = useQueryClient()
  const createDataSink = useCreateDataSink()
  const updateDataSink = useUpdateDataSink()
  const isPending = createDataSink.isPending || updateDataSink.isPending
  const isEdit = dataSink !== undefined
  const isNgsiLd = dataSinkType === DATASINK_TYPES.NGSI_LD
  const typeName = t(`types.${dataSinkType}`)
  const addEntityTypeRef = useRef<HTMLButtonElement>(null)

  const form = useForm<DataStorageFormValues>({
    resolver: zodResolver(dataStorageFormSchemaFor(dataSinkType, isEdit)),
    defaultValues: {
      name: dataSink?.name ?? '',
      description: dataSink?.description ?? '',
      entityTypes: initialEntityTypes(dataSinkType, dataSink, isNewEntityTypeAppended),
    },
  })
  const entityTypeFields = useFieldArray({ control: form.control, name: 'entityTypes', keyName: '_key' })

  const storageTitle = form.watch('name') || typeName
  const entityTypesErrors = form.formState.errors.entityTypes
  const entityTypesError = entityTypesErrors?.root?.message ?? entityTypesErrors?.message

  const removeEntityType = (index: number) => {
    entityTypeFields.remove(index)
    addEntityTypeRef.current?.focus()
  }

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const setEntityTypeError = (entityType: string | null, message: MessageKey): boolean => {
    const index =
      entityType === null ? -1 : form.getValues('entityTypes').findIndex(et => et.entityType.trim() === entityType)
    if (index === -1) return false
    form.setError(`entityTypes.${index}.entityType`, { message })
    return true
  }

  const showSaveError = (error: unknown) => {
    if (setEntityTypeError(ngsiLdEntityTypeTaken(error), 'dataStorages.messages.entityTypeExists')) return
    if (setEntityTypeError(ngsiLdCoreTermEntityType(error), 'dataStorages.messages.entityTypeCoreTerm')) return
    if (isNgsiLdEntityTypeInvalidError(error)) {
      toast.error(t('messages.entityTypeInvalid'))
    } else if (!isEdit && isUniqueConstraintViolationError(error)) {
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, datasetId] })
      toast.error(t('messages.createTypeExists', { type: typeName }))
    } else if (isNotDraftError(error)) {
      toast.error(tPipelineHeader('notDraftError'))
    } else if (isSagaInFlightError(error)) {
      toast.error(tPipelineHeader('sagaInFlightError'))
    } else {
      toast.error(t(isEdit ? 'messages.updateError' : 'messages.createError'))
    }
  }

  const save = async ({ name, description, entityTypes }: DataStorageFormValues): Promise<DataSink> => {
    const entityTypeInputs = toEntityTypeInputs(entityTypes)
    if (dataSink) {
      const tables = dataSink.configuration.tables.map(({ id, name: tableName, element }) => ({
        id,
        name: tableName,
        element,
      }))
      const response = await updateDataSink.mutateAsync({
        datasetId,
        dataSinkId: dataSink.id,
        data: {
          dataSinkType,
          name,
          description: description || undefined,
          configuration: { tables, entityTypes: entityTypeInputs },
        },
      })
      return response.data
    }
    const response = await createDataSink.mutateAsync({
      datasetId,
      data: {
        dataSinkType,
        name,
        description: description || undefined,
        ...(isNgsiLd && { configuration: { entityTypes: entityTypeInputs } }),
      },
    })
    return response.data
  }

  const handleSubmit = async (values: DataStorageFormValues) => {
    let savedDataSink: DataSink
    try {
      savedDataSink = await save(values)
    } catch (error) {
      showSaveError(error)
      return
    }
    toast.success(t(isEdit ? 'messages.updateSuccess' : 'messages.createSuccess'))
    onClose()
    if (!isEdit) onCreated?.(savedDataSink)
  }

  return (
    <Dialog open onOpenChange={handleOpenChange}>
      <DialogContent
        data-testid="dataStorageModal"
        className="max-h-[90vh] overflow-y-auto sm:max-w-xl"
        onCloseAutoFocus={onCloseAutoFocus}
      >
        <DialogHeader className="-mx-6 flex-row items-center gap-3 border-b px-6 pb-4 text-left">
          <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-md border">
            <Database className="h-5 w-5" />
          </div>
          <div className="flex flex-col gap-0.5">
            <DialogTitle>{t(isEdit ? 'modal.editTitle' : 'modal.createTitle', { type: typeName })}</DialogTitle>
            <DialogDescription>{t(`typeSubtitles.${dataSinkType}`)}</DialogDescription>
          </div>
        </DialogHeader>

        <Form {...form}>
          <form id={formId} onSubmit={form.handleSubmit(handleSubmit)} className="flex flex-col gap-4">
            <TextField
              form={form}
              name="name"
              label={t('modal.name')}
              maxLength={MAX_NAME_LENGTH}
              formItemProps={FORM_ITEM_PROPS}
              disabled={isPending || isEdit}
              required
            />
            <FormTextArea
              form={form}
              name="description"
              label={t('modal.description')}
              placeholder={t('modal.descriptionPlaceholder')}
              maxLength={MAX_DESCRIPTION_LENGTH}
              formItemProps={FORM_ITEM_PROPS}
              disabled={isPending || isEdit}
            />

            {isNgsiLd && (
              <section className="flex flex-col gap-3 border-t pt-4" aria-labelledby={`${formId}-entity-types`}>
                <div className="flex flex-col gap-1">
                  <h3 id={`${formId}-entity-types`} className="font-semibold">
                    {t('modal.entityTypes')}
                    <span className="ml-1 text-red-500">*</span>
                  </h3>
                  <p className="text-sm text-muted-foreground">{t('modal.entityTypesHint')}</p>
                  {entityTypesError && (
                    <p role="alert" className="text-sm text-destructive">
                      {tMessages(entityTypesError as MessageKey)}
                    </p>
                  )}
                </div>
                {entityTypeFields.fields.map((field, index) => (
                  <EntityTypeBlock
                    key={field._key}
                    form={form}
                    index={index}
                    isSaved={!!field.id}
                    isDisabled={isPending}
                    storageTitle={storageTitle}
                    onRemove={
                      !field.id && entityTypeFields.fields.length > 1 ? () => removeEntityType(index) : undefined
                    }
                  />
                ))}
                <Button
                  ref={addEntityTypeRef}
                  type="button"
                  variant="link"
                  className="self-start px-0"
                  disabled={isPending}
                  onClick={() =>
                    entityTypeFields.append(emptyEntityType(), {
                      focusName: `entityTypes.${entityTypeFields.fields.length}.dataStructureVersionKey`,
                    })
                  }
                >
                  {t('modal.addEntityType')}
                </Button>
              </section>
            )}
          </form>
        </Form>

        <DialogFooter className="flex gap-2 sm:justify-end">
          <Button data-testid="discardButton" type="button" variant="outline" disabled={isPending} onClick={onClose}>
            {tActions('cancel')}
          </Button>
          <Button data-testid="confirmButton" type="submit" form={formId} disabled={isPending}>
            {t(isEdit ? 'modal.saveChanges' : 'modal.create')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
