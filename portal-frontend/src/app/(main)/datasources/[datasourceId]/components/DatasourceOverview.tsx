'use client'

import { usePathname, useRouter, useSearchParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { type UseFormReturn, useWatch } from 'react-hook-form'

import { useGetDatapools } from '@/app/services/api/datapools/clientRequests'
import { useGetDatastructures } from '@/app/services/api/datastructures/clientRequests'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { GroupRoleAssignmentTable } from '@/components/access-management/AccessManagementTable'
import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { ExitWarningModal } from '@/components/modals/exit-warning-modal/ExitWarningModal'
import { InfoModal } from '@/components/modals/info-modal/InfoModal'
import { PageBackground } from '@/components/page-background/PageBackground'
import { PageContainer } from '@/components/page-container/PageContainer'
import PageEditControls from '@/components/page-edit-controls/PageEditControls'
import { PageHeader } from '@/components/page-header/PageHeader'
import { Tab } from '@/components/segmented-control-bar/SegmentedControlBar'
import { Form } from '@/components/ui/form'
import { CONNECTOR_TYPES } from '@/const/connectors'
import { usePermissions } from '@/hooks/use-permissions'
import { useRegisterUnsavedChanges } from '@/hooks/use-register-unsaved-changes'
import { cn } from '@/lib/utils'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { Datapool } from '@/types/datapools'
import {
  DATAPOOL_SCOPE_TYPES,
  Datasource,
  DATASOURCE_STATUS_TYPES,
  DatasourceStatusType,
  DatasourceTab,
} from '@/types/datasources'
import { ApiCallSnapshots, CollapsedApiCallSections, HttpApiCallForm, HttpApiCallsForm } from '@/types/httpApiCalls'

import { useDatasourceForm } from '../hooks/useDatasourceForm'
import { AccessManagementTab } from './access-management/AccessManagementTab'
import { ApiCallsTab } from './api-calls-tab/ApiCallsTab'
import { BasicInfoTab } from './basic-info/BasicInfoTab'
import { ConnectorTab } from './connector-tab/ConnectorTab'
import { AddDatapoolModal } from './datapools-tab/AddDatapoolModal'
import { DatapoolsTab } from './datapools-tab/DatapoolsTab'
import { DatastructureTab, type DatastructureVersionMeta } from './datastructure-tab/DatastructureTab'
import {
  assignTabVersion,
  buildDatastructureTabs,
  type DatastructureTabInfo,
} from './datastructure-tab/datastructureTabs'

interface DatasourceOverviewProps {
  datasource: Datasource
  initialAssignments: GroupRoleAssignmentTable[]
}

const allTabs: Tab<DatasourceTab>[] = [
  { value: 'basicInfo', label: 'datasources.tabs.basicInfo' },
  { value: 'connector', label: 'datasources.tabs.connector' },
  { value: 'dataStructure', label: 'datasources.tabs.dataStructure' },
  { value: 'apiCalls', label: 'datasources.tabs.apiCalls' },
  { value: 'datapools', label: 'datasources.tabs.datapools' },
  { value: 'accessManagement', label: 'datasources.tabs.accessManagement' },
]

export const DatasourceOverview = (props: DatasourceOverviewProps) => {
  const { datasource, initialAssignments } = props
  const t = useTranslations('datasources')
  const tCommon = useTranslations('common')
  const { hasPermission, hasScopedPermission } = usePermissions()
  const canUpdate = hasScopedPermission(
    PERMISSION_NAMES.DATASOURCE_UPDATE,
    ASSIGNMENT_SCOPE_TYPES.DATASOURCE,
    datasource.id,
  )
  const canRelease = hasScopedPermission(
    PERMISSION_NAMES.DATASOURCE_RELEASE,
    ASSIGNMENT_SCOPE_TYPES.DATASOURCE,
    datasource.id,
  )
  const canReadDatastructures = hasPermission(PERMISSION_NAMES.DATASTRUCTURE_READ)
  const isReleased = datasource.dataSourceStatus === DATASOURCE_STATUS_TYPES.AVAILABLE
  const canEdit = isReleased ? canUpdate && canRelease : canUpdate
  const router = useRouter()
  const searchParams = useSearchParams()
  const pathname = usePathname()
  const [assignedGroups, setAssignedGroups] = useState<GroupRoleAssignmentTable[]>(initialAssignments)

  const scopedDatapoolIds =
    datasource.datapoolScope?.type === DATAPOOL_SCOPE_TYPES.SPECIFIC ? datasource.datapoolScope.datapoolIds : []

  const scopedDatapoolIdsKey = scopedDatapoolIds.join(',')

  const datapoolIdsParam = useMemo(() => {
    if (!scopedDatapoolIdsKey) return undefined
    const params = new URLSearchParams()
    params.set('id', scopedDatapoolIdsKey)
    return params
  }, [scopedDatapoolIdsKey])

  const { data: initialDatapoolsResponse, isLoading: isLoadingDatapools } = useGetDatapools({
    params: datapoolIdsParam,
    isEnabled: scopedDatapoolIds.length > 0,
  })

  const initialDatapools = useMemo<Datapool[]>(
    () => (scopedDatapoolIds.length > 0 ? (initialDatapoolsResponse?.data ?? []) : []),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [initialDatapoolsResponse, scopedDatapoolIdsKey],
  )
  const [assignedDatapools, setAssignedDatapools] = useState<Datapool[]>([])
  const [isAddDatapoolModalOpen, setIsAddDatapoolModalOpen] = useState(false)
  const [isReadOnly, setIsReadOnly] = useState(searchParams.get('mode') !== 'edit' || !canEdit)

  // Derive initial IDs from the datasource's linked version summary
  const initialDatastructureId = datasource.dataStructureVersion?.dataStructureId ?? null
  const initialVersionId = datasource.dataStructureVersion?.id ?? null

  const [selectedDatastructureVersionId, setSelectedDatastructureVersionId] = useState<string | null>(initialVersionId)

  // Key: id of a Data structure version of an API call. Value: id of its Data structure.
  const initialApiCallDataStructureIds = useMemo(
    () =>
      new Map(
        (datasource.apiCallDataStructureVersions ?? []).map(({ dataStructureVersion }) => [
          dataStructureVersion.id,
          dataStructureVersion.dataStructureId,
        ]),
      ),
    [datasource.apiCallDataStructureVersions],
  )
  const [apiCallDataStructureIds, setApiCallDataStructureIds] =
    useState<ReadonlyMap<string, string>>(initialApiCallDataStructureIds)

  useEffect(() => {
    setApiCallDataStructureIds(initialApiCallDataStructureIds)
  }, [initialApiCallDataStructureIds])

  const handleApiCallDataStructureSelect = (versionId: string, dataStructureId: string) =>
    setApiCallDataStructureIds(previous => new Map(previous).set(versionId, dataStructureId))
  const [selectedDatastructureId, setSelectedDatastructureId] = useState<string | null>(initialDatastructureId)

  useEffect(() => {
    setIsReadOnly(searchParams.get('mode') !== 'edit' || !canEdit)
  }, [searchParams, canEdit])

  useEffect(() => {
    setAssignedDatapools(initialDatapools)
  }, [initialDatapools])

  const updateMode = useCallback(
    (isEditing: boolean) => {
      setIsReadOnly(!isEditing)
      const params = new URLSearchParams(searchParams.toString())
      if (isEditing) {
        params.set('mode', 'edit')
      } else {
        params.delete('mode')
      }
      const query = params.toString()
      router.replace(query ? `${pathname}?${query}` : pathname, { scroll: false })
    },
    [pathname, searchParams, router],
  )

  const {
    areAssignmentsDirty,
    areDatapoolsDirty,
    isFormDirty,
    isConnectorChanged,
    form: datasourceForm,
    dataSourceStatus,
    selectedConnectorType,
    hasStatusChanged,
    handleStatusChange,
    canStage,
    canSetDraft,
    completedTabs,
    submitDatasource,
    resetToInitialState: resetDatasourceToInitialState,
    isLoading: isLoadingDatasource,
  } = useDatasourceForm(datasource, assignedGroups, initialAssignments, assignedDatapools, initialDatapools)

  const [selectedTab, setSelectedTab] = useState<DatasourceTab>('basicInfo')
  // Index of the API call to open once the API calls tab shows.
  const [focusedApiCallIndex, setFocusedApiCallIndex] = useState<number | null>(null)
  // Field ids change on every form reset, indexes do not.
  const [editingApiCalls, setEditingApiCalls] = useState<ApiCallSnapshots>(new Map())
  const [collapsedApiCallSections, setCollapsedApiCallSections] = useState<CollapsedApiCallSections>(new Map())
  // Index of each API call at the last save, null for a new API call. Undefined: no change since then.
  const [initialApiCallIndexes, setInitialApiCallIndexes] = useState<ReadonlyArray<number | null>>()
  const [isExitModalOpen, setIsExitModalOpen] = useState(false)
  const [isDraftBlockedModalOpen, setIsDraftBlockedModalOpen] = useState(false)

  const handleStatusSelect = (newStatus: DatasourceStatusType) => {
    if (newStatus === DATASOURCE_STATUS_TYPES.DRAFT && !canSetDraft) {
      setIsDraftBlockedModalOpen(true)
      return
    }
    handleStatusChange(newStatus)
  }

  const hasUnsavedChanges = isFormDirty || areAssignmentsDirty || areDatapoolsDirty || hasStatusChanged

  const isHttpConnector = selectedConnectorType === CONNECTOR_TYPES.HTTP

  const hasAssignedDatastructure = initialDatastructureId !== null
  const tabs = useMemo(
    () =>
      allTabs.filter(tab => {
        if (tab.value === 'dataStructure') return canReadDatastructures || hasAssignedDatastructure
        if (tab.value === 'apiCalls') return isHttpConnector
        return true
      }),
    [canReadDatastructures, hasAssignedDatastructure, isHttpConnector],
  )

  useEffect(() => {
    if (selectedTab === 'apiCalls' && !isHttpConnector) setSelectedTab('connector')
  }, [selectedTab, isHttpConnector])

  useEffect(() => {
    setEditingApiCalls(new Map())
    setCollapsedApiCallSections(new Map())
    setInitialApiCallIndexes(undefined)
  }, [selectedConnectorType])

  // All distinct Data structures in use: the default plus the ones the API calls name.
  const datastructureIdsKey = useMemo(() => {
    const ids = [selectedDatastructureId, ...apiCallDataStructureIds.values()].filter((id): id is string => !!id)
    return [...new Set(ids)].join(',')
  }, [selectedDatastructureId, apiCallDataStructureIds])

  const datastructureIdsParam = useMemo(
    () => (datastructureIdsKey ? new URLSearchParams({ id: datastructureIdsKey }) : undefined),
    [datastructureIdsKey],
  )

  const { data: datastructuresResponse } = useGetDatastructures({
    params: datastructureIdsParam,
    isEnabled: isHttpConnector && canReadDatastructures && datastructureIdsKey.length > 0,
  })

  const datastructureNames = useMemo(() => {
    const names = new Map<string, string>()
    for (const datastructure of datastructuresResponse?.data ?? []) {
      names.set(datastructure.id, datastructure.name)
    }
    return names
  }, [datastructuresResponse])

  const selectedDatastructureName = selectedDatastructureId
    ? datastructureNames.get(selectedDatastructureId)
    : undefined
  const { data: selectedVersionResponse } = useGetDatastructureVersion({
    datastructureId: selectedDatastructureId ?? '',
    versionId: selectedDatastructureVersionId ?? '',
    isEnabled:
      isHttpConnector && canReadDatastructures && !!selectedDatastructureId && !!selectedDatastructureVersionId,
  })
  const loadedVersion = selectedVersionResponse?.data
  const selectedDatastructureVersion =
    loadedVersion?.id === selectedDatastructureVersionId ? (loadedVersion?.version ?? undefined) : undefined

  const watchedApiCalls = useWatch({ control: datasourceForm.control, name: 'configuration.apiCalls' }) as
    HttpApiCallForm[] | undefined

  const datastructureTabs = useMemo(
    () =>
      buildDatastructureTabs({
        defaultDatastructureId: selectedDatastructureId,
        defaultVersionId: selectedDatastructureVersionId,
        apiCalls: watchedApiCalls ?? [],
        apiCallDataStructureIds,
      }),
    [selectedDatastructureId, selectedDatastructureVersionId, watchedApiCalls, apiCallDataStructureIds],
  )

  const datastructureVersionMeta = useMemo(() => {
    const meta = new Map<string, DatastructureVersionMeta>()
    if (selectedDatastructureId && selectedDatastructureVersionId) {
      const defaultStatus =
        loadedVersion?.id === selectedDatastructureVersionId ? loadedVersion?.dataStructureVersionStatus : undefined
      meta.set(`${selectedDatastructureId}/${selectedDatastructureVersionId}`, {
        name: selectedDatastructureName,
        version: selectedDatastructureVersion,
        status: defaultStatus,
      })
    }
    for (const { dataStructureVersion } of datasource.apiCallDataStructureVersions ?? []) {
      meta.set(`${dataStructureVersion.dataStructureId}/${dataStructureVersion.id}`, {
        name: datastructureNames.get(dataStructureVersion.dataStructureId),
        version: dataStructureVersion.version,
        status: dataStructureVersion.dataStructureVersionStatus,
      })
    }
    return meta
  }, [
    selectedDatastructureId,
    selectedDatastructureVersionId,
    selectedDatastructureName,
    selectedDatastructureVersion,
    loadedVersion,
    datasource.apiCallDataStructureVersions,
    datastructureNames,
  ])

  const getInitialApiCallIndexes = () => {
    const initialApiCalls = (datasourceForm.formState.defaultValues?.configuration?.apiCalls ?? []) as HttpApiCallForm[]
    return initialApiCallIndexes ?? initialApiCalls.map((_, index) => index)
  }

  const handleApiCallAdd = () => setInitialApiCallIndexes([...getInitialApiCallIndexes(), null])

  const handleApiCallRemove = (removedIndex: number) =>
    setInitialApiCallIndexes(getInitialApiCallIndexes().filter((_, index) => index !== removedIndex))

  // Call after the form holds the saved values.
  const syncApiCallViews = (toInitialIndex: (index: number) => number | null) => {
    const initialApiCalls = (datasourceForm.getValues('configuration.apiCalls') ?? []) as HttpApiCallForm[]
    const editingEntries = [...editingApiCalls.keys()].flatMap(index => {
      const initialIndex = toInitialIndex(index)
      return initialIndex === null
        ? []
        : [[initialIndex, structuredClone(initialApiCalls[initialIndex] ?? null)] as const]
    })
    const collapsedEntries = [...collapsedApiCallSections].flatMap(([index, sections]) => {
      const initialIndex = toInitialIndex(index)
      return initialIndex === null ? [] : [[initialIndex, sections] as const]
    })
    setEditingApiCalls(new Map(editingEntries))
    setCollapsedApiCallSections(new Map(collapsedEntries))
    setInitialApiCallIndexes(undefined)
  }

  const resetToInitialState = () => {
    const initialIndexes = getInitialApiCallIndexes()
    resetDatasourceToInitialState()
    datasourceForm.reset()
    syncApiCallViews(index => initialIndexes[index] ?? null)
    setAssignedGroups(initialAssignments)
    setAssignedDatapools(initialDatapools)
    setSelectedDatastructureId(initialDatastructureId)
    setSelectedDatastructureVersionId(initialVersionId)
  }

  const handleSave = () =>
    submitDatasource(() => {
      setAssignedGroups(prev => prev.filter(g => g.assignedRoles.length > 0))
      syncApiCallViews(index => index)
      router.refresh()
    })

  const handleSaveForUnsavedChanges = () =>
    submitDatasource(() => {
      setAssignedGroups(prev => prev.filter(g => g.assignedRoles.length > 0))
      syncApiCallViews(index => index)
    })

  useRegisterUnsavedChanges(hasUnsavedChanges, handleSaveForUnsavedChanges)

  const handleExit = () => {
    if (hasUnsavedChanges) {
      setIsExitModalOpen(true)
    } else {
      resetToInitialState()
      updateMode(false)
      setAssignedGroups(initialAssignments)
    }
  }

  const handleDiscardAndExit = () => {
    setIsExitModalOpen(false)
    updateMode(false)
    resetToInitialState()
  }

  const handleSaveAndExit = async () => {
    await submitDatasource(() => {
      setAssignedGroups(prev => prev.filter(g => g.assignedRoles.length > 0))
      syncApiCallViews(index => index)
      setIsExitModalOpen(false)
      updateMode(false)
    })
  }

  const handleAssignVersion = (tab: DatastructureTabInfo, versionId: string | null, datastructureId: string | null) => {
    const writeOptions = { shouldDirty: true, shouldValidate: true }
    const apiCallsForm = datasourceForm as unknown as UseFormReturn<HttpApiCallsForm>
    assignTabVersion(tab, versionId, datastructureId, {
      setDefaultVersion: (nextVersionId, nextDatastructureId) => {
        setSelectedDatastructureId(nextDatastructureId)
        setSelectedDatastructureVersionId(nextVersionId)
        datasourceForm.setValue('dataStructureVersionId', nextVersionId, writeOptions)
      },
      setApiCallVersion: (apiCallIndex, nextVersionId) =>
        apiCallsForm.setValue(
          `configuration.apiCalls.${apiCallIndex}.dataStructureVersionId`,
          nextVersionId,
          writeOptions,
        ),
      rememberDatastructure: handleApiCallDataStructureSelect,
    })
  }

  const handleOpenApiCall = (apiCallIndex: number) => {
    setFocusedApiCallIndex(apiCallIndex)
    setSelectedTab('apiCalls')
  }

  const isConfirmButtonDisabled =
    !hasUnsavedChanges ||
    !!datasourceForm.formState.errors.name ||
    (dataSourceStatus !== DATASOURCE_STATUS_TYPES.DRAFT && Object.keys(datasourceForm.formState.errors).length > 0) ||
    isLoadingDatasource

  const renderTabContent = () => {
    switch (selectedTab) {
      case 'basicInfo':
        return <BasicInfoTab form={datasourceForm} isReadOnly={isReadOnly} />
      case 'connector':
        return (
          <ConnectorTab
            form={datasourceForm}
            datasourceId={datasource.id}
            connectorType={selectedConnectorType}
            isConnectorComplete={completedTabs.includes('connector')}
            isConnectorChanged={isConnectorChanged}
            isReadOnly={isReadOnly}
            isDatasourceReleased={isReleased}
          />
        )
      case 'dataStructure':
        return (
          <DatastructureTab
            datasourceTitle={datasource.name}
            tabs={datastructureTabs}
            versionMeta={datastructureVersionMeta}
            onAssignVersion={handleAssignVersion}
            apiCalls={isHttpConnector ? (watchedApiCalls ?? []) : undefined}
            onOpenApiCall={handleOpenApiCall}
            isReadOnly={isReadOnly}
            isDatasourceInUseByReleased={datasource.inUseByReleased}
            isDatasourceReleased={isReleased}
          />
        )
      case 'apiCalls':
        return (
          <ApiCallsTab
            form={datasourceForm}
            datasourceId={datasource.id}
            isConnectorComplete={completedTabs.includes('connector')}
            isConnectorChanged={isConnectorChanged}
            isReadOnly={isReadOnly}
            isDatasourceReleased={isReleased}
            datasourceTitle={datasource.name}
            dataStructureName={selectedDatastructureName}
            dataStructureVersion={selectedDatastructureVersion}
            dataStructureIds={apiCallDataStructureIds}
            onDataStructureSelect={handleApiCallDataStructureSelect}
            editingApiCalls={editingApiCalls}
            collapsedSections={collapsedApiCallSections}
            onEditingApiCallsChange={setEditingApiCalls}
            onApiCallAdd={handleApiCallAdd}
            onApiCallRemove={handleApiCallRemove}
            onCollapsedSectionsChange={setCollapsedApiCallSections}
            focusApiCallIndex={focusedApiCallIndex}
            onApiCallFocused={() => setFocusedApiCallIndex(null)}
          />
        )
      case 'datapools':
        return (
          <DatapoolsTab
            form={datasourceForm}
            isReadOnly={isReadOnly}
            assignedDatapools={assignedDatapools}
            isLoadingDatapools={isLoadingDatapools}
            onDeleteDatapool={id => setAssignedDatapools(prev => prev.filter(dp => dp.id !== id))}
            onOpenAddModal={() => setIsAddDatapoolModalOpen(true)}
          />
        )
      case 'accessManagement':
        return (
          <AccessManagementTab
            assignedGroups={assignedGroups}
            onAssignedGroupsChange={setAssignedGroups}
            isReadOnly={isReadOnly}
          />
        )
      default:
        return null
    }
  }

  return (
    <PageContainer testId="datasourceOverviewPage" headerType="withSubTabsOrSubtitle" className="overflow-hidden">
      <PageHeader
        title={datasource.name}
        segmentedControlBarProps={{
          tabs,
          selectedTab: selectedTab,
          onTabChange: setSelectedTab,
          completedTabs,
          tabsWithNoCompletionStatus: ['accessManagement', 'datapools'], // Access Management and Datapools tabs have no required fields, so they should not show completion status
          hasCompletionStatus: true,
        }}
        customElement={
          <PageEditControls<DatasourceStatusType>
            isInUseByReleased={datasource.inUseByReleased}
            statusProps={{
              status: dataSourceStatus,
              onStatusChange: handleStatusSelect,
              statusOptions: Object.values(DATASOURCE_STATUS_TYPES),
              canStage,
              canRelease,
              availableHint: !canRelease ? tCommon('messages.releasePermissionRequiredHint') : undefined,
            }}
            confirmButtonType="button"
            onConfirmClick={handleSave}
            isConfirmButtonDisabled={isConfirmButtonDisabled}
            isCancelButtonDisabled={isLoadingDatasource}
            onCancelClick={handleExit}
            hasCard={false}
            canEdit={canEdit}
            isReadOnly={isReadOnly}
            onEditClick={() => updateMode(true)}
            cancelButtonTitle={tCommon('actions.exit')}
            wrapperClassname="w-auto"
          />
        }
      />
      <PageBackground className="overflow-y-auto" hasBackground={!isReadOnly}>
        <Form {...datasourceForm}>
          <form
            data-testid="datasourceEditForm"
            aria-label={`${tCommon('form')} ${t('edit.basicInfo.title')}`}
            onSubmit={e => e.preventDefault()}
            className={cn(selectedTab === 'dataStructure' && 'h-full')}
          >
            {isLoadingDatasource ? <LoadingSpinner className="h-75" /> : renderTabContent()}
          </form>
        </Form>
      </PageBackground>

      <ExitWarningModal
        open={isExitModalOpen}
        isLoading={isLoadingDatasource}
        onOpenChange={setIsExitModalOpen}
        onDiscard={handleDiscardAndExit}
        onConfirm={handleSaveAndExit}
      />

      <InfoModal
        open={isDraftBlockedModalOpen}
        title={tCommon('draftBlockedModal.title')}
        description={tCommon('draftBlockedModal.description')}
        onOpenChange={setIsDraftBlockedModalOpen}
        onClose={() => setIsDraftBlockedModalOpen(false)}
      />

      <AddDatapoolModal
        open={isAddDatapoolModalOpen}
        onOpenChange={setIsAddDatapoolModalOpen}
        assignedDatapoolIds={assignedDatapools.map(dp => dp.id)}
        onAddDatapools={newDatapools => setAssignedDatapools(prev => [...prev, ...newDatapools])}
      />
    </PageContainer>
  )
}
