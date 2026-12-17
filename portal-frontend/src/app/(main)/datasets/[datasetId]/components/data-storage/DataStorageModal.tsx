'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { Database } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId, useRef, useState } from 'react'
import { useFieldArray, useForm } from 'react-hook-form'
import { toast } from 'sonner'

import {
  DATASINKS_QUERY_KEY,
  dataSinksQueryOptions,
  useCreateDataSink,
  useUpdateDataSink,
} from '@/app/services/api/datasets/datasinks/clientRequests'
import { LAYERS_QUERY_KEY, useGetLayers } from '@/app/services/api/datasets/layers/clientRequests'
import { PIPELINES_QUERY_KEY, useGetPipelines } from '@/app/services/api/pipelines/clientRequests'
import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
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
import { useConfirmation } from '@/hooks/use-confirmation'
import { useFocusReturn } from '@/hooks/use-focus-return'
import type { MessageKey } from '@/i18n/messageKeys'
import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from '@/types/common'
import {
  DataSink,
  DATASINK_STATUS,
  DATASINK_TYPES,
  type DataSinkTable,
  DataSinkType,
  dataStorageFormSchemaFor,
  type DataStorageFormValues,
} from '@/types/datasinks'
import { activeTablesOf, pipelinesUsingEntityType, pipelinesUsingTable, tableOfId } from '@/utils/dataStorages'
import {
  isNgsiLdEntityTypeInvalidError,
  isNotDraftError,
  isResourceInUseError,
  isSagaInFlightError,
  isTableSelectedBySinkNodeError,
  isUniqueConstraintViolationError,
  ngsiLdCoreTermEntityType,
  ngsiLdEntityTypeTaken,
  takenTableName,
  unconfirmedTableNames,
} from '@/utils/errors'

import {
  emptyEntityType,
  emptyTable,
  hasTablesRemovedMeanwhile,
  initialFormValues,
  removedTablesOf,
  reservedTableNamesOf,
  scheduledTablesOf,
  toEntityTypeInputs,
  toTableInputs,
  withEntityTypesAddedMeanwhile,
  withTablesAddedMeanwhile,
} from './dataStorageFormValues'
import { EntityTypeBlock } from './EntityTypeBlock'
import { GeoTableBlock } from './GeoTableBlock'
import { ScheduledTableBlock } from './ScheduledTableBlock'

interface DataStorageModalProps {
  datasetId: string
  dataSinkType: DataSinkType
  dataSink?: DataSink
  isNewEntityTypeAppended?: boolean
  isNewTableAppended?: boolean
  canPickDataStructures?: boolean
  onClose: () => void
  onCloseAutoFocus?: (event: Event) => void
  onCreated?: (dataSink: DataSink) => void
}

interface RemovalImpact {
  tableNames: string[]
  isDataLoss: boolean
  hasLayers: boolean
  layerTitles: string[]
}

const FORM_ITEM_PROPS = { className: 'flex flex-col gap-2' }

/** A saved table of the dialog is no longer active in the latest storage. */
class DataStorageChangedError extends Error {}

export const DataStorageModal = (props: DataStorageModalProps) => {
  const {
    datasetId,
    dataSinkType,
    dataSink,
    isNewEntityTypeAppended = false,
    isNewTableAppended = false,
    canPickDataStructures = true,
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
  const isPostgis = dataSinkType === DATASINK_TYPES.POSTGIS
  const addEntityTypeRef = useRef<HTMLButtonElement>(null)
  const addTableRef = useRef<HTMLButtonElement>(null)
  const saveButtonRef = useRef<HTMLButtonElement>(null)
  const removedTableIdsRef = useRef(new Set<string>())
  const { confirm: confirmRemoval, dialog: removalDialog } = useConfirmation()
  const [removalImpact, setRemovalImpact] = useState<RemovalImpact | null>(null)
  const { returnFocusRef: removalFocusRef, handleCloseAutoFocus: handleRemovalCloseAutoFocus } = useFocusReturn()
  const layersQuery = useGetLayers(datasetId, { isEnabled: isEdit && isPostgis })
  const pipelinesQuery = useGetPipelines(datasetId, { isEnabled: isEdit })
  const pipelines = pipelinesQuery.data?.data
  const isPipelineUsageUnknown = isEdit && pipelines === undefined
  const isPipelineLoadFailed = isPipelineUsageUnknown && pipelinesQuery.isError
  const [isChangedMeanwhile, setIsChangedMeanwhile] = useState(false)

  const form = useForm<DataStorageFormValues>({
    resolver: (values, context, options) =>
      zodResolver(
        dataStorageFormSchemaFor(dataSinkType, {
          isEdit,
          reservedTableNames: reservedTableNamesOf(dataSink, removedTableIdsRef.current),
        }),
      )(values, context, options),
    defaultValues: initialFormValues({ dataSinkType, dataSink, isNewEntityTypeAppended, isNewTableAppended }),
  })
  const entityTypeFields = useFieldArray({ control: form.control, name: 'entityTypes', keyName: '_key' })
  const tableFields = useFieldArray({ control: form.control, name: 'tables', keyName: '_key' })

  const storageTitle = form.watch('name') || typeName
  const entityTypesErrors = form.formState.errors.entityTypes
  const entityTypesError = entityTypesErrors?.root?.message ?? entityTypesErrors?.message
  const tablesErrors = form.formState.errors.tables
  const tablesError = tablesErrors?.root?.message ?? tablesErrors?.message

  const removeEntityType = (index: number) => {
    entityTypeFields.remove(index)
    addEntityTypeRef.current?.focus()
  }

  const removalImpactOf = (table: DataSinkTable): RemovalImpact => {
    const layers = (layersQuery.data?.data ?? []).filter(layer => layer.tableId === table.id)
    return {
      tableNames: [table.name],
      isDataLoss: table.status === DATASINK_STATUS.PROVISIONED,
      hasLayers: layers.length > 0 || table.inUseByLayer,
      layerTitles: layers.map(layer => layer.title),
    }
  }

  const removeTable = async (index: number, savedTable: DataSinkTable | undefined, trigger: HTMLButtonElement) => {
    const impact = savedTable && removalImpactOf(savedTable)
    if (impact && (impact.isDataLoss || impact.hasLayers)) {
      removalFocusRef.current = trigger
      setRemovalImpact(impact)
      if (!(await confirmRemoval())) return
      removalFocusRef.current = addTableRef.current
    }
    if (savedTable) removedTableIdsRef.current.add(savedTable.id)
    tableFields.remove(index)
    addTableRef.current?.focus()
  }

  const isTableRemovable = () => isEdit || tableFields.fields.length > 1

  const pipelineNamesOfTable = (tableId: string | undefined): string[] =>
    tableId && pipelines ? pipelinesUsingTable(pipelines, tableId).map(pipeline => pipeline.name) : []

  const pipelineNamesOfEntityType = (entityTypeId: string | undefined): string[] =>
    entityTypeId && pipelines ? pipelinesUsingEntityType(pipelines, entityTypeId).map(pipeline => pipeline.name) : []

  const isTableRemoveBlocked = (savedTable: DataSinkTable | undefined, pipelineNames: string[]): boolean => {
    if (!savedTable) return false
    return isPipelineUsageUnknown || pipelineNames.length > 0
  }

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const setEntityTypeError = (entityType: string | null, message: MessageKey): boolean => {
    const index =
      entityType === null ? -1 : form.getValues('entityTypes').findIndex(et => et.entityType.trim() === entityType)
    if (index === -1) return false
    form.setError(`entityTypes.${index}.entityType`, { message })
    form.setFocus(`entityTypes.${index}.dataStructureVersionKey`)
    return true
  }

  const setTableError = (tableName: string | null): boolean => {
    const name = tableName?.toLowerCase()
    const index = form.getValues('tables').findLastIndex(table => table.name.trim().toLowerCase() === name)
    if (index === -1) return false
    form.setError(
      `tables.${index}.name`,
      { message: 'dataStorages.modal.mainTableNameTaken' satisfies MessageKey },
      { shouldFocus: true },
    )
    return true
  }

  const showSaveError = (error: unknown) => {
    if (error instanceof DataStorageChangedError) {
      setIsChangedMeanwhile(true)
      return
    }
    if (setTableError(takenTableName(error))) return
    if (isTableSelectedBySinkNodeError(error)) {
      queryClient.invalidateQueries({ queryKey: [PIPELINES_QUERY_KEY, datasetId] })
      toast.error(t('modal.tableInUse'))
      return
    }
    if (isPostgis && isResourceInUseError(error)) {
      setIsChangedMeanwhile(true)
      return
    }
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

  const latestDataSinkOf = async (savedDataSink: DataSink): Promise<DataSink | undefined> => {
    const { data } = await queryClient.fetchQuery({ ...dataSinksQueryOptions(datasetId), staleTime: 0 })
    return data.find(latest => latest.id === savedDataSink.id)
  }

  const save = async (values: DataStorageFormValues, isDataLossConfirmed: boolean): Promise<DataSink> => {
    const { name, description, entityTypes, tables } = values
    const entityTypeInputs = toEntityTypeInputs(entityTypes)
    const tableInputs = toTableInputs(tables)
    if (dataSink) {
      const latest = isPostgis || isNgsiLd ? await latestDataSinkOf(dataSink) : undefined
      const latestTables = activeTablesOf(latest)
      if (latest && hasTablesRemovedMeanwhile(tableInputs, latestTables)) throw new DataStorageChangedError()
      const response = await updateDataSink.mutateAsync({
        datasetId,
        dataSinkId: dataSink.id,
        data: {
          dataSinkType,
          name,
          description: description || undefined,
          configuration: {
            tables: withTablesAddedMeanwhile(tableInputs, latestTables, removedTableIdsRef.current),
            entityTypes: withEntityTypesAddedMeanwhile(entityTypeInputs, latest?.configuration.entityTypes ?? []),
          },
        },
        isDataLossConfirmed,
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
        ...(isPostgis && { configuration: { tables: tableInputs } }),
      },
    })
    return response.data
  }

  // Asks for the data loss of removed tables that were provisioned after the modal opened.
  const confirmLateDataLoss = (tableNames: string[]): Promise<boolean> => {
    queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, datasetId] })
    removalFocusRef.current = saveButtonRef.current
    setRemovalImpact({ tableNames, isDataLoss: true, hasLayers: false, layerTitles: [] })
    return confirmRemoval()
  }

  const saveWithDataLossCheck = async (
    values: DataStorageFormValues,
    isDataLoss: boolean,
  ): Promise<DataSink | null> => {
    try {
      return await save(values, isDataLoss)
    } catch (error) {
      const lateTableNames = isDataLoss ? [] : unconfirmedTableNames(error)
      if (lateTableNames.length === 0) {
        showSaveError(error)
        return null
      }
      if (!(await confirmLateDataLoss(lateTableNames))) return null
    }
    try {
      return await save(values, true)
    } catch (error) {
      showSaveError(error)
      return null
    }
  }

  const handleSubmit = async (values: DataStorageFormValues) => {
    const removedTables = removedTablesOf(dataSink, values.tables)
    const isDataLoss = removedTables.some(table => table.status === DATASINK_STATUS.PROVISIONED)
    const savedDataSink = await saveWithDataLossCheck(values, isDataLoss)
    if (!savedDataSink) return
    if (removedTables.length > 0) queryClient.invalidateQueries({ queryKey: [LAYERS_QUERY_KEY, datasetId] })
    toast.success(t(isEdit ? 'messages.updateSuccess' : 'messages.createSuccess'))
    onClose()
    if (!isEdit) onCreated?.(savedDataSink)
  }

  const reloadChangedStorage = async () => {
    if (!dataSink) return
    try {
      const latest = await latestDataSinkOf(dataSink)
      if (!latest) {
        onClose()
        return
      }
      removedTableIdsRef.current.clear()
      form.reset(
        initialFormValues({
          dataSinkType,
          dataSink: latest,
          isNewEntityTypeAppended: false,
          isNewTableAppended: false,
        }),
      )
      setIsChangedMeanwhile(false)
    } catch {
      toast.error(tMessages('common.errors.loadingError'))
    }
  }

  return (
    <Dialog open onOpenChange={handleOpenChange}>
      <DialogContent
        data-testid="dataStorageModal"
        className="max-h-[90vh] overflow-y-auto sm:max-w-3xl"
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
              disabled={isPending}
              required
            />
            <FormTextArea
              form={form}
              name="description"
              label={t('modal.description')}
              placeholder={t('modal.descriptionPlaceholder')}
              maxLength={MAX_DESCRIPTION_LENGTH}
              formItemProps={FORM_ITEM_PROPS}
              disabled={isPending}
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
                    pipelineNames={pipelineNamesOfEntityType(field.id)}
                    isDisabled={isPending}
                    storageTitle={storageTitle}
                    onRemove={
                      !field.id && entityTypeFields.fields.length > 1 ? () => removeEntityType(index) : undefined
                    }
                  />
                ))}
                {canPickDataStructures && (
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
                )}
              </section>
            )}

            {isPostgis && (
              <section className="flex flex-col gap-3 border-t pt-4" aria-labelledby={`${formId}-tables`}>
                <div className="flex flex-col gap-1">
                  <h3 id={`${formId}-tables`} className="font-semibold">
                    {t('modal.tables')}
                    {!isEdit && <span className="ml-1 text-red-500">*</span>}
                  </h3>
                  {isPipelineLoadFailed && (
                    <p className="text-sm text-muted-foreground">{t('modal.pipelinesLoadError')}</p>
                  )}
                  {tablesError && (
                    <p role="alert" className="text-sm text-destructive">
                      {tMessages(tablesError as MessageKey)}
                    </p>
                  )}
                </div>
                {tableFields.fields.map((field, index) => {
                  const savedTable = field.id ? tableOfId(dataSink, field.id) : undefined
                  const pipelineNames = pipelineNamesOfTable(field.id)
                  return (
                    <GeoTableBlock
                      key={field._key}
                      form={form}
                      index={index}
                      savedTable={savedTable}
                      pipelineNames={pipelineNames}
                      isDisabled={isPending}
                      isRemoveBlocked={isTableRemoveBlocked(savedTable, pipelineNames)}
                      isUsageUnknown={isPipelineUsageUnknown}
                      canPickDataStructure={canPickDataStructures}
                      storageTitle={storageTitle}
                      onRemove={isTableRemovable() ? trigger => removeTable(index, savedTable, trigger) : undefined}
                    />
                  )
                })}
                {scheduledTablesOf(dataSink).map(table => (
                  <ScheduledTableBlock key={table.id} table={table} />
                ))}
                {canPickDataStructures && (
                  <Button
                    ref={addTableRef}
                    type="button"
                    variant="link"
                    className="self-start px-0"
                    disabled={isPending}
                    onClick={() =>
                      tableFields.append(emptyTable(), {
                        focusName: `tables.${tableFields.fields.length}.dataStructureVersionKey`,
                      })
                    }
                  >
                    {t('modal.addTable')}
                  </Button>
                )}
              </section>
            )}
          </form>
        </Form>

        {isChangedMeanwhile && (
          <div className="flex items-center gap-4 text-sm" role="alert" data-testid="dataStorageChangedMeanwhile">
            <span>{t('modal.changedMeanwhile')}</span>
            <Button type="button" variant="outline" size="sm" onClick={reloadChangedStorage}>
              {tMessages('common.errors.tryAgain')}
            </Button>
          </div>
        )}

        <DialogFooter className="flex gap-2 sm:justify-end">
          <Button data-testid="discardButton" type="button" variant="outline" disabled={isPending} onClick={onClose}>
            {tActions('cancel')}
          </Button>
          <Button
            ref={saveButtonRef}
            data-testid="confirmButton"
            type="submit"
            form={formId}
            disabled={isPending || isChangedMeanwhile}
          >
            {t(isEdit ? 'modal.saveChanges' : 'modal.create')}
          </Button>
        </DialogFooter>
      </DialogContent>
      <WarningModal
        open={removalDialog.open}
        onOpenChange={isOpen => !isOpen && removalDialog.onCancel()}
        title={
          removalImpact?.isDataLoss
            ? t('modal.dataLossTitle', { count: removalImpact.tableNames.length })
            : t('modal.layerLossTitle')
        }
        description={
          <div className="flex flex-col gap-2">
            {removalImpact?.isDataLoss && (
              <p>
                {t('modal.dataLossText', {
                  count: removalImpact.tableNames.length,
                  names: removalImpact.tableNames.join(', '),
                })}
              </p>
            )}
            {removalImpact?.hasLayers && (
              <p>
                {t('modal.layerLossText', {
                  count: removalImpact.layerTitles.length,
                  names: removalImpact.layerTitles.join(', '),
                })}
              </p>
            )}
          </div>
        }
        confirmButtonTitle={t('modal.remove')}
        onDiscard={removalDialog.onCancel}
        onConfirm={removalDialog.onConfirm}
        onCloseAutoFocus={handleRemovalCloseAutoFocus}
      />
    </Dialog>
  )
}
