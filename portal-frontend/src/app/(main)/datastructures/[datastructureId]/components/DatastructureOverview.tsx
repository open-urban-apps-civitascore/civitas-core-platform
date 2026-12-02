'use client'

import { usePathname, useRouter, useSearchParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useCallback, useEffect, useRef, useState, useTransition } from 'react'

import { GroupRoleAssignmentTable } from '@/components/access-management/AccessManagementTable'
import { LoadingSpinner } from '@/components/loading-spinner/LoadingSpinner'
import { ExitWarningModal } from '@/components/modals/exit-warning-modal/ExitWarningModal'
import { InfoModal } from '@/components/modals/info-modal/InfoModal'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { PageBackground } from '@/components/page-background/PageBackground'
import { PageContainer } from '@/components/page-container/PageContainer'
import PageEditControls from '@/components/page-edit-controls/PageEditControls'
import { PageHeader } from '@/components/page-header/PageHeader'
import { Tab } from '@/components/segmented-control-bar/SegmentedControlBar'
import { Form } from '@/components/ui/form'
import { useDatastructurePermissions } from '@/hooks/use-datastructure-permissions'
import { usePermissions } from '@/hooks/use-permissions'
import { useRegisterUnsavedChanges } from '@/hooks/use-register-unsaved-changes'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { Datastructure, DatastructureTab } from '@/types/datastructures'

import { DuplicateModal } from '../../components/duplicate-modal/DuplicateModal'
import { duplicationOptionsOf } from '../../components/duplicate-modal/duplicationOptions'
import { SaveBeforeDuplicateModal } from '../../components/duplicate-modal/SaveBeforeDuplicateModal'
import { useDatastructureVersionActions } from '../../hooks/useDatastructureVersionActions'
import { useDatastructure } from '../hooks/useDatastructure'
import { useDatastructureEditor } from '../hooks/useDatastructureEditor'
import { useDuplicationFlow } from '../hooks/useDuplicationFlow'
import { AccessManagementTab } from './access-management-tab/AccessManagementTab'
import { BasicInfoTab } from './basic-info-tab/BasicInfoTab'
import { StructureDefinition } from './structure-definition-tab/StructureDefinition'

export const tabs: Tab<DatastructureTab>[] = [
  {
    value: 'basicInfo',
    label: 'datastructures.tabs.basicInfo',
  },
  {
    value: 'structureDefinition',
    label: 'datastructures.tabs.structureDefinition',
  },
  {
    value: 'accessManagement',
    label: 'datastructures.tabs.accessManagement',
  },
]

interface DatastructureOverviewProps {
  datastructure: Datastructure
  initialAssignments: GroupRoleAssignmentTable[]
}

export const DatastructureOverview = (props: DatastructureOverviewProps) => {
  const { datastructure, initialAssignments } = props
  const t = useTranslations('datastructures')
  const searchParams = useSearchParams()
  const router = useRouter()
  const pathname = usePathname()

  const tCommon = useTranslations('common')
  const tVersions = useTranslations('datastructureVersions')
  const { canEdit, canRelease, canDelete } = useDatastructurePermissions(datastructure)
  const { hasPermissionInScope } = usePermissions()
  const { canDuplicate } = duplicationOptionsOf({
    canEdit,
    canCreateDatastructure: hasPermissionInScope(PERMISSION_NAMES.DATASTRUCTURE_CREATE, ASSIGNMENT_SCOPE_TYPES.TENANT),
    type: datastructure.type,
  })
  const [isRefreshing, startRefreshTransition] = useTransition()
  const refreshPage = useCallback(() => startRefreshTransition(() => router.refresh()), [router])
  const versionActions = useDatastructureVersionActions({ refresh: refreshPage })
  const [isSavingAll, setIsSavingAll] = useState(false)
  const isSavingAllRef = useRef(false)
  const isDiscardRequested = Boolean(versionActions.versionToDelete?.deleteLocally)

  const [isExitModalOpen, setIsExitModalOpen] = useState(false)
  const [isReadOnly, setIsReadOnly] = useState(searchParams.get('mode') !== 'edit' || !canEdit)
  const [assignedGroups, setAssignedGroups] = useState<GroupRoleAssignmentTable[]>(initialAssignments)

  useEffect(() => {
    setIsReadOnly(searchParams.get('mode') !== 'edit' || !canEdit)
  }, [searchParams, canEdit])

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
    completedTabs,
    form: datastructureForm,
    hasFormErrors,
    isLoading: isUpdatingDatastructure,
    resetToInitialState,
    saveDatastructure,
    selectedTab,
    setSelectedTab,
  } = useDatastructure({ datastructure, assignedGroups, initialAssignments })

  const editor = useDatastructureEditor({
    datastructure,
    isEnabled: selectedTab === 'structureDefinition',
    isPageReadOnly: isReadOnly,
    canRelease,
    isSaveLocked: isSavingAll || isRefreshing || versionActions.isDeleting,
  })

  const typeLabel = t(`type.${datastructure.type}`)

  const hasDatastructureChanges = datastructureForm.formState.isDirty || areAssignmentsDirty
  const hasUnsavedChanges = hasDatastructureChanges || editor.hasUnsavedVersions
  const isLoading =
    isUpdatingDatastructure || isSavingAll || editor.isSavingVersions || isRefreshing || versionActions.isDeleting
  const isConfirmButtonDisabled = !hasUnsavedChanges || hasFormErrors || isLoading

  const exitEditMode = () => {
    resetToInitialState()
    editor.resetAllVersions()
    setAssignedGroups(initialAssignments)
    // The save stays locked until the navigation has finished.
    startRefreshTransition(() => updateMode(false))
  }

  const handleDiscardAndExit = () => {
    exitEditMode()
    setIsExitModalOpen(false)
  }

  // afterSave runs while the save is still locked.
  const saveAll = async (afterSave: (isSaved: boolean, hasSentRequest: boolean) => void): Promise<boolean> => {
    if (isSavingAllRef.current || !editor.validateVersions()) return false
    isSavingAllRef.current = true
    setIsSavingAll(true)
    try {
      const isDatastructureSaved = hasDatastructureChanges ? await saveDatastructure(false) : true
      if (hasDatastructureChanges && isDatastructureSaved) {
        setAssignedGroups(prev => prev.filter(g => g.assignedRoles.length > 0))
      }
      const versions = await editor.saveAllVersions()
      const isSaved = isDatastructureSaved && versions.isSaved
      afterSave(isSaved, hasDatastructureChanges || versions.hasSentRequest)
      return isSaved
    } finally {
      isSavingAllRef.current = false
      setIsSavingAll(false)
    }
  }

  // Before a navigation (shouldRefresh false) only a failed save refreshes.
  const handleSave = (shouldRefresh = true) =>
    saveAll((isSaved, hasSentRequest) => {
      if (hasSentRequest && (shouldRefresh || !isSaved)) refreshPage()
    })

  const handleSaveAndExit = () =>
    saveAll((isSaved, hasSentRequest) => {
      if (isSaved) {
        setIsExitModalOpen(false)
        startRefreshTransition(() => updateMode(false))
      } else if (hasSentRequest) {
        refreshPage()
      }
    })

  const handleExit = () => {
    if (hasUnsavedChanges) setIsExitModalOpen(true)
    else exitEditMode()
  }

  useRegisterUnsavedChanges(hasUnsavedChanges, () => handleSave(false), true)

  const duplication = useDuplicationFlow({
    datastructure,
    refreshPage,
    activateVersionWhenListed: editor.activateVersionWhenListed,
    hasUnsavedChanges,
    saveAll,
    savedIdOf: editor.savedIdOf,
    isSaving: isSavingAll || isRefreshing,
    isRefreshing,
  })

  const renderTabContent = () => {
    switch (selectedTab) {
      case 'basicInfo':
        return <BasicInfoTab form={datastructureForm} isReadOnly={isReadOnly} />
      case 'structureDefinition':
        return (
          <StructureDefinition
            editor={editor}
            datastructure={datastructure}
            isPageReadOnly={isReadOnly}
            canDelete={canDelete}
            canRelease={canRelease}
            versionActions={versionActions}
            onDuplicateVersion={canDuplicate ? duplication.requestDuplicate : undefined}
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
    <PageContainer testId="datastructureOverviewPage" headerType="withSubTabsOrSubtitle" className="overflow-hidden">
      <PageHeader
        title={datastructure.name}
        badgeTitle={typeLabel}
        segmentedControlBarProps={{
          tabs,
          selectedTab: selectedTab,
          onTabChange: setSelectedTab,
          disabledTabs: isLoading ? tabs.map(tab => tab.value).filter(tab => tab !== selectedTab) : [],
          completedTabs,
          tabsWithNoCompletionStatus: ['accessManagement'],
          hasCompletionStatus: true,
        }}
        customElement={
          <PageEditControls
            confirmButtonType="button"
            onConfirmClick={() => handleSave()}
            isConfirmButtonDisabled={isConfirmButtonDisabled}
            isCancelButtonDisabled={isLoading}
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
        <Form {...datastructureForm}>
          <form
            data-testid="datastructureEditForm"
            aria-label={`${tCommon('form')} ${t('edit.basicInfo.title')}`}
            onSubmit={e => e.preventDefault()}
            className="h-full"
          >
            {isLoading && selectedTab !== 'structureDefinition' ? (
              <LoadingSpinner className="h-[300px]" />
            ) : (
              renderTabContent()
            )}
          </form>
        </Form>
      </PageBackground>

      <ExitWarningModal
        open={isExitModalOpen}
        isLoading={isLoading}
        onOpenChange={setIsExitModalOpen}
        onDiscard={handleDiscardAndExit}
        onConfirm={handleSaveAndExit}
      />
      <InfoModal
        open={versionActions.isInUseInfoOpen}
        title={tVersions('infoModal.title')}
        description={tVersions('infoModal.description')}
        onClose={versionActions.closeInUseInfo}
      />
      <WarningModal
        open={!!versionActions.versionToDelete}
        title={tVersions(isDiscardRequested ? 'discardConfirm.title' : 'deleteConfirm.title')}
        description={tVersions(isDiscardRequested ? 'discardConfirm.description' : 'deleteConfirm.description')}
        onDiscard={versionActions.cancelDeletion}
        confirmButtonTitle={isDiscardRequested ? tVersions('discardConfirm.confirm') : tCommon('actions.delete')}
        onConfirm={versionActions.deleteVersion}
        isLoading={versionActions.isDeleting}
      />
      <SaveBeforeDuplicateModal {...duplication.saveFirstProps} />
      {duplication.modalProps && <DuplicateModal {...duplication.modalProps} />}
    </PageContainer>
  )
}
