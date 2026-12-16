'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { useRouter, useSearchParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { FormEvent, useEffect, useMemo, useRef, useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { toast } from 'sonner'

import {
  useMoveDataset,
  usePatchDataset,
  useReleaseDataset,
  useStageDataset,
  useUnreleaseDataset,
  useUnstageDataset,
  useUpdateReadyDatasetMeta,
  useUpdateReleasedDatasetMeta,
} from '@/app/services/api/datasets/clientRequests'
import { useGetDataSinks } from '@/app/services/api/datasets/datasinks/clientRequests'
import { useGetVisualizations } from '@/app/services/api/visualizations/clientRequests'
import { ContentCard } from '@/components/content-card/ContentCard'
import { FooterElement } from '@/components/form/FooterElement'
import { ExitWarningModal } from '@/components/modals/exit-warning-modal/ExitWarningModal'
import { InfoModal } from '@/components/modals/info-modal/InfoModal'
import { NoDataPage } from '@/components/no-data/no-data-page/NoDataPage'
import { PageBackground } from '@/components/page-background/PageBackground'
import { PageContainer } from '@/components/page-container/PageContainer'
import PageEditControls from '@/components/page-edit-controls/PageEditControls'
import { PageHeader } from '@/components/page-header/PageHeader'
import { BasicTooltip } from '@/components/tooltip/Tooltip'
import { Checkbox } from '@/components/ui/checkbox'
import { Form, FormControl, FormField, FormItem, FormLabel } from '@/components/ui/form'
import { hasScopedDatasetPermission, useDatasetPermissions } from '@/hooks/use-dataset-permissions'
import { useError } from '@/hooks/use-error'
import { usePermissions } from '@/hooks/use-permissions'
import { useRegisterUnsavedChanges } from '@/hooks/use-register-unsaved-changes'
import { cn } from '@/lib/utils'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { SelectOption } from '@/types/common'
import { PERMISSION_NAMES } from '@/types/currentUser'
import {
  CompletionStepData,
  Dataset,
  DATASET_STATUS_TYPES,
  DatasetFormAvailableSchema,
  DatasetFormDraft,
  DatasetFormDraftSchema,
  DatasetStatusTypes,
  DatasetUpdateApiData,
  DatasetUpdateApiSchema,
} from '@/types/datasets'
import { toVisualization } from '@/types/visualizations'
import { isActiveDataSink } from '@/utils/dataStorages'
import {
  isDatapoolScopeViolationError,
  isDatasetPoolChangedError,
  isNotFoundError,
  isPermissionsError,
  isReleaseBlockedError,
  isSagaInFlightError,
} from '@/utils/errors'
import { pickDirtyValues } from '@/utils/form'

import { mapDatasetToFormData } from '../../../utils/mappers'
import { BaseInfoForm } from '../../components/BaseInfoForm'
import { CompletionStep } from '../../components/CompletionStep'
import { DataStorageList } from './DataStorageList'
import { PipelineList } from './PipelineList'
import { VisualizationList } from './VisualizationList'

interface DatasetOverviewProps {
  dataset: Dataset
  groupCount: number
  roleCount: number
  testId?: string
  datapoolOptions: SelectOption[]
  dashboardPublicUrl?: string
}

// While a saga runs or a dashboard is set up, the page reads the dashboards again at this interval.
const DASHBOARD_SYNC_POLL_INTERVAL_MS = 5000
// After this time (5 minutes) the page stops to poll, so that a page that stays open does not poll for ever.
const DASHBOARD_SYNC_MAX_POLL_MS = 300_000

export const DatasetOverview = (props: DatasetOverviewProps) => {
  const { dataset, groupCount, roleCount, testId, datapoolOptions, dashboardPublicUrl = '' } = props
  const t = useTranslations('datasets')
  const tCommon = useTranslations('common')

  const router = useRouter()
  const { handleFormValidationError } = useError()
  const { hasScopedPermission } = usePermissions()

  const serverStatus = dataset.dataSetStatus ?? DATASET_STATUS_TYPES.DRAFT
  const [dataSetStatus, setDataSetStatus] = useState<DatasetStatusTypes>(serverStatus)
  const isSelectedDraftState = dataSetStatus === DATASET_STATUS_TYPES.DRAFT
  const isServerDraftState = serverStatus === DATASET_STATUS_TYPES.DRAFT
  const isServerReadyState = serverStatus === DATASET_STATUS_TYPES.READY
  const hasStatusChanged = dataSetStatus !== serverStatus

  const {
    canEditMetadata,
    canRelease,
    canViewApis,
    canEditApis,
    canCreatePipeline,
    canDeletePipeline,
    canEditDataStorages,
  } = useDatasetPermissions(dataset)
  // The same right the dashboard service checks for dashboard changes.
  const canManageVisualizations = hasScopedPermission(
    PERMISSION_NAMES.DATASET_DASHBOARD_UPDATE,
    ASSIGNMENT_SCOPE_TYPES.DATASET,
    dataset.id,
    dataset.datapool?.id,
  )

  const searchParams = useSearchParams()
  const mode = searchParams.get('mode')

  const { pipelines, namedApis } = dataset
  const pipelineList = pipelines ?? []
  const namedApiList = namedApis ?? []
  const {
    data: dataSinksData,
    isError: isDataSinkListLoadError,
    refetch: refetchDataSinks,
  } = useGetDataSinks(dataset.id)
  const isDataSinkListLoaded = dataSinksData !== undefined
  const dataSinkList = useMemo(() => dataSinksData?.data ?? [], [dataSinksData])
  // Reading dashboards needs a dashboard right; the update right includes viewing.
  const canViewVisualizations =
    canManageVisualizations ||
    hasScopedPermission(
      PERMISSION_NAMES.DATASET_DASHBOARD_READ,
      ASSIGNMENT_SCOPE_TYPES.DATASET,
      dataset.id,
      dataset.datapool?.id,
    )
  const {
    data: visualizationsData,
    isError: isVisualizationsLoadError,
    refetch: refetchVisualizations,
  } = useGetVisualizations(dataset.id, canViewVisualizations)
  const queryClient = useQueryClient()
  const visualizationList = useMemo(
    () => (visualizationsData?.data ?? []).map(toVisualization),
    [visualizationsData?.data],
  )

  const [isEditing, setIsEditing] = useState(mode === 'edit')
  const isFormReadOnly = !isEditing || !canEditMetadata
  const [isExitModalOpen, setIsExitModalOpen] = useState(false)
  const [isReleaseBlockedModalOpen, setIsReleaseBlockedModalOpen] = useState(false)

  const updateDataset = usePatchDataset()
  const moveDataset = useMoveDataset()
  const updateReadyMeta = useUpdateReadyDatasetMeta()
  const updateReleasedMeta = useUpdateReleasedDatasetMeta()
  const stageDataset = useStageDataset()
  const unstageDataset = useUnstageDataset()
  const releaseDataset = useReleaseDataset()
  const unreleaseDataset = useUnreleaseDataset()

  const isLoading =
    updateDataset.isPending ||
    moveDataset.isPending ||
    updateReadyMeta.isPending ||
    updateReleasedMeta.isPending ||
    stageDataset.isPending ||
    unstageDataset.isPending ||
    releaseDataset.isPending ||
    unreleaseDataset.isPending

  const form = useForm<DatasetFormDraft>({
    resolver: zodResolver(DatasetFormDraftSchema),
    mode: 'onChange',
    defaultValues: mapDatasetToFormData(dataset),
  })

  // Reset form and local status when dataset prop changes (e.g. after router.refresh())
  useEffect(() => {
    const formData = mapDatasetToFormData(dataset)
    form.reset(formData)
    setDataSetStatus(serverStatus)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dataset])

  const hasUnsavedChanges = form.formState.isDirty || hasStatusChanged

  const isAvailable =
    serverStatus === DATASET_STATUS_TYPES.AVAILABLE || dataSetStatus === DATASET_STATUS_TYPES.AVAILABLE
  const hasProvisioningDashboard = visualizationList.some(
    visualization => !visualization.externalDashboardId && !visualization.syncFailed,
  )
  const isDashboardSyncPolling = isAvailable && (!!dataset.pendingSagaType || hasProvisioningDashboard)
  const dashboardSyncPollStartedAt = useRef<number | null>(null)

  // Reads the dashboards again, and the Dataset while its saga runs, so that the saga state, the
  // badges and the access hint do not stay old. Stops when the saga ends or after the maximum time.
  useEffect(() => {
    if (!isDashboardSyncPolling) {
      dashboardSyncPollStartedAt.current = null
      return
    }
    dashboardSyncPollStartedAt.current ??= Date.now()
    const startedAt = dashboardSyncPollStartedAt.current
    const timer = window.setInterval(() => {
      if (Date.now() - startedAt >= DASHBOARD_SYNC_MAX_POLL_MS) {
        window.clearInterval(timer)
        return
      }
      queryClient.invalidateQueries({ queryKey: [`datasets/${dataset.id}/visualizations`] })
      // A refresh resets the form, so it waits while the form has changes.
      if (dataset.pendingSagaType && !hasUnsavedChanges) router.refresh()
    }, DASHBOARD_SYNC_POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [dataset.id, dataset.pendingSagaType, hasUnsavedChanges, isDashboardSyncPolling, queryClient, router])
  const hasOnlyStatusChanges = !form.formState.isDirty && hasStatusChanged

  const formValues = useWatch({ control: form.control })

  const isFormStageable = useMemo(() => DatasetFormAvailableSchema.safeParse(formValues).success, [formValues])
  // A Dataset is distributable through a Pipeline, any Data storage (even one scheduled for
  // deletion, as the release runs that deletion), or a named API.
  const hasDistribution = !!dataset.pipelines?.length || dataSinkList.length > 0 || !!dataset.namedApis?.length
  const canStage = isFormStageable && hasDistribution
  // Until the Data storages are loaded, only an invalid form reverts the status.
  const shouldRevertToDraft = !isFormStageable || (isDataSinkListLoaded && !hasDistribution)

  // Auto-revert status to draft when required fields become invalid
  const revalidateDraftMode = () => {
    const isReadyOrAvailable =
      dataSetStatus === DATASET_STATUS_TYPES.READY || dataSetStatus === DATASET_STATUS_TYPES.AVAILABLE
    if (isReadyOrAvailable && shouldRevertToDraft) {
      setDataSetStatus(DATASET_STATUS_TYPES.DRAFT)
      toast.info(tCommon('info.switchMode'))
    }
  }

  useEffect(() => {
    if (isSelectedDraftState) {
      form.clearErrors()
    } else {
      void form.trigger()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isSelectedDraftState])

  useEffect(() => {
    revalidateDraftMode()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [shouldRevertToDraft, dataSetStatus])

  const getTransitionSteps = (
    oldStatus: DatasetStatusTypes,
    newStatus: DatasetStatusTypes,
  ): ((id: string) => Promise<unknown>)[] => {
    if (oldStatus === newStatus) return []

    const transitions: Record<string, ((id: string) => Promise<unknown>)[]> = {
      'DRAFT->READY': [stageDataset.mutateAsync],
      'READY->DRAFT': [unstageDataset.mutateAsync],
      'READY->AVAILABLE': [releaseDataset.mutateAsync],
      'AVAILABLE->READY': [unreleaseDataset.mutateAsync],
      'DRAFT->AVAILABLE': [stageDataset.mutateAsync, releaseDataset.mutateAsync],
      'AVAILABLE->DRAFT': [unreleaseDataset.mutateAsync, unstageDataset.mutateAsync],
    }

    return transitions[`${oldStatus}->${newStatus}`] ?? []
  }

  const showMoveError = (error: unknown) => {
    if (isPermissionsError(error)) {
      toast.error(t('messages.moveForbidden'))
    } else if (isNotFoundError(error)) {
      toast.error(t('messages.moveTargetNotFound'))
    } else if (isDatasetPoolChangedError(error)) {
      toast.error(t('messages.poolChangedError'))
    } else if (isSagaInFlightError(error)) {
      toast.error(t('messages.sagaInFlightError'))
    } else if (isDatapoolScopeViolationError(error)) {
      toast.error(t('messages.datasourceScopeViolation'))
    } else {
      toast.error(t('messages.moveError'))
    }
  }

  // In the new Data pool the user may lack read access.
  const reloadAfterMove = (movedDataset: Dataset | undefined) => {
    if (hasScopedDatasetPermission(hasScopedPermission, PERMISSION_NAMES.DATASET_READ, movedDataset)) {
      router.refresh()
    } else {
      router.push('/datasets')
    }
  }

  const handleSaveAndTransition = async (formData: DatasetFormDraft) => {
    const oldPoolId = dataset.datapool?.id ?? null
    const newPoolId = formData.datapoolId ?? null
    const hasPoolChanged = newPoolId !== oldPoolId
    let movedDataset: Dataset | undefined
    let hasMoved = false

    try {
      // Step 1: Validate the form data and prepare the save of the changed fields
      let saveFields: (() => Promise<unknown>) | undefined
      if (form.formState.isDirty) {
        const { dirtyFields } = form.formState
        const valuesForValidation = { ...formData, id: dataset.id }
        const parsed = isServerDraftState
          ? DatasetUpdateApiSchema.safeParse(valuesForValidation)
          : DatasetFormAvailableSchema.safeParse(valuesForValidation)

        if (!parsed.success) {
          handleFormValidationError(parsed.error)
          return false
        }

        if (Object.keys(dirtyFields).some(key => key !== 'datapoolId')) {
          const fieldsToUpdate = pickDirtyValues(parsed.data, dirtyFields)
          const updateData: DatasetUpdateApiData = {
            id: dataset.id,
            name: formData.name,
            ...fieldsToUpdate,
          }

          saveFields = () => {
            if (isServerDraftState) return updateDataset.mutateAsync(updateData)
            if (isServerReadyState) return updateReadyMeta.mutateAsync({ ...parsed.data, id: dataset.id })
            return updateReleasedMeta.mutateAsync({ ...parsed.data, id: dataset.id })
          }
        }
      }

      // Step 2: Move to the selected Data pool. The move comes first: saving the fields of a published Dataset starts
      // a saga, and a move is refused while a saga runs.
      if (hasPoolChanged) {
        try {
          const { data } = await moveDataset.mutateAsync({ id: dataset.id, datapoolId: newPoolId })
          hasMoved = true
          movedDataset = data
          toast.success(t('messages.moveSuccess'))
        } catch (moveError) {
          showMoveError(moveError)
          // A running saga blocks the field save too. Nothing was saved, so the changed fields stay in the form.
          if (isSagaInFlightError(moveError)) {
            form.resetField('datapoolId')
            return false
          }
          // Nothing changed for the user, so the changed fields are still saved
          if (saveFields) {
            await saveFields()
            toast.success(t('messages.updateSuccess'))
          }
          form.reset({ ...formData, datapoolId: oldPoolId })
          router.refresh()
          return false
        }
      }

      // Step 3: Save the changed fields. After a move this fails when the move took the right to edit away.
      if (saveFields) {
        try {
          await saveFields()
        } catch (saveError) {
          if (!hasMoved || isReleaseBlockedError(saveError)) throw saveError
          reloadAfterMove(movedDataset)
          toast.error(
            isPermissionsError(saveError)
              ? t('messages.changesNotSavedAfterMoveForbidden')
              : t('messages.changesNotSavedAfterMove'),
          )
          return false
        }
      }

      // Step 4: Execute status transitions
      const steps = getTransitionSteps(serverStatus, dataSetStatus)
      for (const step of steps) {
        await step(dataset.id)
      }

      // Success message
      if (steps.length > 0) {
        const messageMap: Record<string, string> = {
          'DRAFT->READY': t('messages.stageSuccess'),
          'READY->DRAFT': t('messages.unstageSuccess'),
          'READY->AVAILABLE': t('messages.releaseSuccess'),
          'AVAILABLE->READY': t('messages.unreleaseSuccess'),
          'DRAFT->AVAILABLE': t('messages.releaseSuccess'),
          'AVAILABLE->DRAFT': t('messages.unstageSuccess'),
        }
        toast.success(messageMap[`${serverStatus}->${dataSetStatus}`] ?? t('messages.updateSuccess'))
      } else if (saveFields) {
        toast.success(t('messages.updateSuccess'))
      }

      form.reset(formData)
      if (hasMoved) {
        reloadAfterMove(movedDataset)
      } else {
        router.refresh()
      }
      return true
    } catch (error) {
      const isReleaseBlocked = isReleaseBlockedError(error)
      if (hasMoved) {
        reloadAfterMove(movedDataset)
      } else if (isReleaseBlocked) {
        router.refresh()
      }
      if (isReleaseBlocked) {
        setDataSetStatus(serverStatus)
        setIsReleaseBlockedModalOpen(true)
      } else if (isDatapoolScopeViolationError(error)) {
        toast.error(t('messages.datasourceScopeViolation'))
      } else if (isSagaInFlightError(error)) {
        toast.error(t('messages.sagaInFlightError'))
      } else {
        toast.error(t('messages.transitionError'))
      }
      return false
    }
  }

  const handleSave = async (): Promise<boolean> => {
    // If only status changed (form not dirty), call transition directly
    let isSaved = false
    if (hasOnlyStatusChanges) {
      isSaved = await handleSaveAndTransition(form.getValues() as DatasetFormDraft)
    } else {
      await form.handleSubmit(async data => {
        isSaved = await handleSaveAndTransition(data as DatasetFormDraft)
      })()
    }

    return isSaved
  }

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    void handleSave()
  }

  const handleStatusChange = (newStatus: DatasetStatusTypes) => {
    setDataSetStatus(newStatus)
  }

  const handleExit = () => {
    if (hasUnsavedChanges) {
      setIsExitModalOpen(true)
    } else {
      setIsEditing(false)
      setDataSetStatus(serverStatus)
    }
  }

  const handleDiscardAndExit = () => {
    setIsExitModalOpen(false)
    form.reset(mapDatasetToFormData(dataset))
    setDataSetStatus(serverStatus)
    setIsEditing(false)
  }

  const handleSaveAndExit = () => {
    // Handle status-only change (form not dirty)
    if (hasOnlyStatusChanges) {
      void handleSaveAndTransition(form.getValues() as DatasetFormDraft).then(isSaved => {
        setIsExitModalOpen(false)
        if (isSaved) setIsEditing(false)
      })
      return
    }

    void form.handleSubmit(data => {
      void handleSaveAndTransition(data as DatasetFormDraft).then(isSaved => {
        setIsExitModalOpen(false)
        if (isSaved) setIsEditing(false)
      })
    })()
  }

  useRegisterUnsavedChanges(hasUnsavedChanges, handleSave)

  const getList = (title: string, items: string[]) => (
    <div className="w-[50%] grid grid-cols-2 mt-2">
      <h4>{title}</h4>
      <ul className="list-none">
        {items.map(item => (
          <li key={item} className="font-normal text-sm">
            {item}
          </li>
        ))}
      </ul>
    </div>
  )

  const completionSteps: CompletionStepData[] = [
    {
      title: t('overview.completion.dataFlow.title'),
      description: t('overview.completion.dataFlow.description'),
      isCompleted: pipelineList.length > 0 || dataSinkList.some(isActiveDataSink) || namedApiList.length > 0,
      buttons: [],
      content: (
        <>
          <PipelineList
            datasetId={dataset.id}
            pipelines={pipelineList}
            canCreatePipeline={canCreatePipeline && isSelectedDraftState}
            canDeletePipeline={canDeletePipeline && isSelectedDraftState}
          />
          <div className="border-t" />
          <DataStorageList
            datasetId={dataset.id}
            dataSinks={dataSinkList}
            isLoaded={isDataSinkListLoaded}
            isLoadError={isDataSinkListLoadError}
            onRetry={() => void refetchDataSinks()}
            apis={namedApiList}
            canEditApis={canEditApis && isSelectedDraftState}
            canViewApis={canViewApis}
            canCreateStorage={canEditDataStorages && isSelectedDraftState && isDataSinkListLoaded}
            canEditStorages={canEditDataStorages && isSelectedDraftState}
            pipelines={pipelineList}
            isOpenDataAccess={dataset.openDataAccess}
          />
        </>
      ),
    },
    ...(canViewVisualizations
      ? [
          {
            title: t('overview.completion.visualizations.title'),
            showSeparator: true,
            isCompleted: visualizationList.length > 0,
            buttons: [],
            content: (
              <VisualizationList
                dashboardPublicUrl={dashboardPublicUrl}
                datasetId={dataset.id}
                visualizations={visualizationList}
                canEdit={canManageVisualizations}
                canCreate={canManageVisualizations && isServerDraftState && isSelectedDraftState}
                isDatasetAvailable={serverStatus === DATASET_STATUS_TYPES.AVAILABLE}
                isAccessPending={dataset.dashboardAccessStale ?? false}
                isOpenDataAccess={dataset.openDataAccess}
                isLoadError={isVisualizationsLoadError}
                onRetry={() => void refetchVisualizations()}
              />
            ),
          },
        ]
      : []),
    {
      title: t('overview.completion.accessManagement.title'),
      buttons: [
        {
          text: isFormReadOnly
            ? t('overview.completion.accessManagement.button.readOnly')
            : t('overview.completion.accessManagement.button.editable'),
          routeParam: 'access-management',
        },
      ],
      content: (
        <>
          {groupCount > 0 || roleCount > 0 ? (
            <>
              {groupCount > 0 && getList(t('overview.completion.accessManagement.groups'), [String(groupCount)])}
              {roleCount > 0 && getList(t('overview.completion.accessManagement.roles'), [String(roleCount)])}
            </>
          ) : (
            <div>{t('overview.completion.accessManagement.noAssignments')}</div>
          )}
          <div className="mt-6 pt-4 border-t">
            <FormField
              control={form.control}
              name="openDataAccess"
              render={({ field }) => (
                <BasicTooltip
                  className="bg-primary text-primary-foreground rounded-md p-2 text-sm max-w-xs"
                  tooltipContent={<div>{t('overview.completion.accessManagement.openDataAccessHint')}</div>}
                >
                  <FormItem className="w-[50%] grid grid-cols-2 gap-0 mt-2">
                    <FormLabel className="font-semibold text-base">
                      {t('overview.completion.accessManagement.openDataAccess')}
                    </FormLabel>
                    <FormControl>
                      <Checkbox checked={field.value} onCheckedChange={field.onChange} disabled={isFormReadOnly} />
                    </FormControl>
                  </FormItem>
                </BasicTooltip>
              )}
            />
          </div>
        </>
      ),
    },
  ]

  const customElementEditMode = (
    <PageEditControls<DatasetStatusTypes>
      statusProps={{
        status: dataSetStatus,
        onStatusChange: handleStatusChange,
        statusOptions: Object.values(DATASET_STATUS_TYPES),
        canStage,
        canRelease,
        availableHint: !canRelease ? tCommon('messages.releasePermissionRequiredHint') : undefined,
      }}
      confirmButtonType="submit"
      formId="dataset-form"
      isConfirmButtonDisabled={!hasUnsavedChanges || isLoading}
      onCancelClick={() => {
        handleExit()
      }}
      hasCard={false}
      isReadOnly={isFormReadOnly}
      onEditClick={() => setIsEditing(true)}
      canEdit={canEditMetadata}
      cancelButtonTitle={tCommon('actions.exit')}
    />
  )

  if (!dataset) {
    return <NoDataPage title={tCommon('noData')} />
  }

  return (
    <PageContainer testId={testId} headerType="onlyTitle" className="overflow-auto">
      <PageHeader title={dataset.name} customElement={customElementEditMode} />

      <PageBackground className="overflow-y-auto" hasBackground={!isFormReadOnly}>
        <Form {...form}>
          <form
            id="dataset-form"
            data-testid="datasetBaseInfoForm"
            aria-label={`${tCommon('form')} ${t('overview.info.title')}`}
            onSubmit={handleSubmit}
            className="h-full"
          >
            <ContentCard className={cn('h-auto')} footerElement={<FooterElement areAllFieldsRequired />}>
              <BaseInfoForm
                form={form}
                isReadOnly={isFormReadOnly}
                isLoading={isLoading}
                datapoolOptions={datapoolOptions}
                dataset={dataset}
              />
            </ContentCard>

            <div className="mt-6">
              {completionSteps.map(step => (
                <ContentCard key={step.title} className="w-full, h-auto mb-6">
                  <CompletionStep step={step} datasetId={dataset.id} />
                </ContentCard>
              ))}
            </div>
          </form>
        </Form>
      </PageBackground>

      <ExitWarningModal
        open={isExitModalOpen}
        onDiscard={handleDiscardAndExit}
        onConfirm={handleSaveAndExit}
        isLoading={isLoading}
        onOpenChange={setIsExitModalOpen}
      />

      <InfoModal
        open={isReleaseBlockedModalOpen}
        title={t('releaseBlockedModal.title')}
        description={t('releaseBlockedModal.description')}
        onOpenChange={setIsReleaseBlockedModalOpen}
        onClose={() => setIsReleaseBlockedModalOpen(false)}
      />
    </PageContainer>
  )
}
