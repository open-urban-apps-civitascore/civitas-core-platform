import { ChevronsDownUp, ChevronsUpDown, Play, Trash2 } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { get, UseFormReturn, useWatch } from 'react-hook-form'

import { TableDropdownMenu } from '@/components/dropdown-menu/TableDropdownMenu'
import { HttpStatusBadge } from '@/components/http-status-badge/HttpStatusBadge'
import { Button } from '@/components/ui/button'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { API_CALL_SECTIONS, HTTP_METHODS } from '@/const/connectors'
import { cn } from '@/lib/utils'
import { DatasourceFormDraft } from '@/types/datasources'
import { ApiCallSection, HttpApiCallForm, HttpApiCallsForm } from '@/types/httpApiCalls'
import { formatPathWithQuery } from '@/utils/connectors'

import { DataChangingTestModal } from '../connector-tab/connection-test/DataChangingTestModal'
import { useConnectionTest } from '../connector-tab/connection-test/useConnectionTest'
import { ApiCallDataStructure } from './ApiCallDataStructure'
import { ApiCallEntries } from './ApiCallEntries'
import { ApiCallHeader } from './ApiCallHeader'
import { ApiCallPagination } from './ApiCallPagination'
import { ApiCallRequest } from './ApiCallRequest'
import { ApiCallResponse } from './ApiCallResponse'
import { useApiCallDataStructureVersion } from './useApiCallDataStructureVersion'

// Form fields of each section with inputs; an error in one of them marks the section.
const SECTION_FIELDS = {
  request: ['method', 'path', 'name', 'queryParameters', 'headers', 'body'],
  entries: ['entriesPath'],
  dataStructure: ['dataStructureVersionId'],
  pagination: ['pagination'],
} as const satisfies Partial<Record<ApiCallSection, readonly (keyof HttpApiCallForm)[]>>

interface ApiCallItemProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  datasourceId: string
  isConnectorComplete: boolean
  isConnectorChanged: boolean
  isEditing: boolean
  collapsedSections: ReadonlySet<ApiCallSection>
  isDisabled: boolean
  datasourceTitle: string
  // Name of the Data structure of the Data source, which an API call without its own uses.
  dataStructureName?: string
  // Version of the Data structure of the Data source.
  dataStructureVersion?: string
  // Id of the Data structure of the version that the API call names, null when unknown.
  dataStructureId: string | null
  onDataStructureSelect: (versionId: string | null, dataStructureId: string | null) => void
  onEdit: () => void
  onCollapsedSectionsChange: (collapsedSections: ReadonlySet<ApiCallSection>) => void
  onDelete: () => void
  onClose: () => void
  onCancel: () => void
}

export const ApiCallItem = (props: ApiCallItemProps) => {
  const {
    form,
    index,
    datasourceId,
    isConnectorComplete,
    isConnectorChanged,
    isEditing,
    collapsedSections,
    isDisabled,
    datasourceTitle,
    dataStructureName,
    dataStructureVersion,
    dataStructureId,
    onDataStructureSelect,
    onEdit,
    onCollapsedSectionsChange,
    onDelete,
    onClose,
    onCancel,
  } = props
  const t = useTranslations('datasources.apiCallsTab')
  const tActions = useTranslations('common.actions')
  const tConnectionTest = useTranslations('datasources.connectorTab.connectionTest')

  const apiCallPath = `configuration.apiCalls.${index}` as const
  const apiCall = useWatch({ control: form.control, name: apiCallPath })

  const displayName = apiCall?.name || t('unnamed')
  const pathWithQuery = formatPathWithQuery(apiCall?.path ?? '', apiCall?.queryParameters ?? [])
  const hasError = !!get(form.formState.errors, apiCallPath)
  const hasSectionError = (section: keyof typeof SECTION_FIELDS) =>
    SECTION_FIELDS[section].some(field => !!get(form.formState.errors, `${apiCallPath}.${field}`))
  const ownDataStructure = useApiCallDataStructureVersion(dataStructureId, apiCall?.dataStructureVersionId)
  const test = useConnectionTest({
    // The connection test reads the whole connector; HttpApiCallsForm types only its HTTP part.
    form: form as unknown as UseFormReturn<DatasourceFormDraft>,
    datasourceId,
    apiCallIndex: index,
    isConnectorComplete,
    isConnectorChanged,
    onRun: () => showResponse(),
  })
  const httpStatus = test.status.result?.httpStatus
  const isRequestOpen = !collapsedSections.has('request')
  const isEntriesOpen = !collapsedSections.has('entries')
  const isDataStructureOpen = !collapsedSections.has('dataStructure')
  const isPaginationOpen = !collapsedSections.has('pagination')
  const isResponseOpen = !collapsedSections.has('response')
  const isAnySectionOpen = API_CALL_SECTIONS.some(section => !collapsedSections.has(section))
  const toggleAllLabel = isAnySectionOpen ? t('collapseAll') : t('expandAll')
  const borderClassName = cn('rounded-md border', hasError ? 'border-destructive' : 'border-transparent')

  const handleSectionOpenChange = (section: ApiCallSection, isOpen: boolean) => {
    const nextCollapsedSections = new Set(collapsedSections)
    if (isOpen) {
      nextCollapsedSections.delete(section)
    } else {
      nextCollapsedSections.add(section)
    }
    onCollapsedSectionsChange(nextCollapsedSections)
  }

  // Opens the response of the API call; a closed API call opens with only its response open.
  const showResponse = () => {
    if (isEditing) {
      handleSectionOpenChange('response', true)
      return
    }
    onEdit()
    onCollapsedSectionsChange(new Set(API_CALL_SECTIONS.filter(section => section !== 'response')))
  }

  const handleToggleAll = () => onCollapsedSectionsChange(new Set(isAnySectionOpen ? API_CALL_SECTIONS : []))

  const header = (
    <ApiCallHeader
      method={apiCall?.method ?? HTTP_METHODS.GET}
      name={displayName}
      pathWithQuery={pathWithQuery}
      dataStructureName={apiCall?.dataStructureVersionId ? ownDataStructure.name : dataStructureName}
      dataStructureVersion={
        apiCall?.dataStructureVersionId ? (ownDataStructure.version?.version ?? undefined) : dataStructureVersion
      }
      isOpen={isEditing}
    />
  )

  // Closing through the header works like Apply: the changes stay in the form.
  const toggleHeader = (
    <button
      type="button"
      aria-expanded={isEditing}
      className="flex min-w-0 flex-1 text-left"
      onClick={isEditing ? onClose : onEdit}
    >
      {header}
    </button>
  )

  const testButton = (
    <Button
      type="button"
      variant="outline"
      size="sm"
      aria-label={t('testApiCall', { name: displayName })}
      disabled={!test.canTest || test.isRunning}
      onClick={() => test.start()}
    >
      <Play />
      {t('test')}
    </Button>
  )

  const testControls = (
    <>
      {httpStatus != null &&
        (isEditing ? (
          <HttpStatusBadge status={httpStatus} />
        ) : (
          // A closed API call shows only the status; a click opens its response.
          <button type="button" aria-label={t('showResponse', { name: displayName })} onClick={showResponse}>
            <HttpStatusBadge status={httpStatus} />
          </button>
        ))}
      {test.canTest ? (
        testButton
      ) : (
        <Tooltip>
          <TooltipTrigger asChild>
            <span tabIndex={0}>{testButton}</span>
          </TooltipTrigger>
          <TooltipContent>
            {test.isIncomplete
              ? tConnectionTest(test.isContentTypeMissing ? 'contentTypeMissingHint' : 'httpIncompleteHint')
              : tConnectionTest('invalidHint')}
          </TooltipContent>
        </Tooltip>
      )}
    </>
  )

  const dataChangingTestModal = (
    <DataChangingTestModal test={test.dataChangingTest} onConfirm={test.confirm} onCancel={test.cancel} />
  )

  const actionsMenu = !isDisabled && (
    <TableDropdownMenu
      menuItems={[{ label: tActions('delete'), icon: Trash2, onClick: onDelete }]}
      triggerLabel={t('moreActions', { name: displayName })}
    />
  )

  if (!isEditing) {
    return (
      <div className={borderClassName}>
        <div className="flex items-center gap-3 px-2 py-3 hover:bg-accent">
          {toggleHeader}
          {testControls}
          {actionsMenu}
        </div>
        {dataChangingTestModal}
      </div>
    )
  }

  return (
    <div className={cn('flex flex-col gap-4 px-2 py-3', borderClassName)}>
      <div className="flex items-center gap-3">
        {toggleHeader}
        {testControls}
        <Tooltip>
          <TooltipTrigger asChild>
            <Button type="button" variant="outline" size="icon" aria-label={toggleAllLabel} onClick={handleToggleAll}>
              {isAnySectionOpen ? <ChevronsDownUp /> : <ChevronsUpDown />}
            </Button>
          </TooltipTrigger>
          <TooltipContent>{toggleAllLabel}</TooltipContent>
        </Tooltip>
        {actionsMenu}
      </div>
      {dataChangingTestModal}

      <div className="flex flex-col gap-3 pl-8">
        <ApiCallRequest
          form={form}
          index={index}
          isOpen={isRequestOpen}
          isDisabled={isDisabled}
          hasError={hasSectionError('request')}
          onOpenChange={isOpen => handleSectionOpenChange('request', isOpen)}
        />

        <ApiCallEntries
          form={form}
          index={index}
          isOpen={isEntriesOpen}
          isDisabled={isDisabled}
          hasError={hasSectionError('entries')}
          onOpenChange={isOpen => handleSectionOpenChange('entries', isOpen)}
        />

        <ApiCallDataStructure
          form={form}
          index={index}
          isOpen={isDataStructureOpen}
          isDisabled={isDisabled}
          hasError={hasSectionError('dataStructure')}
          datasourceTitle={datasourceTitle}
          dataStructureId={dataStructureId}
          defaultDataStructureName={dataStructureName}
          onOpenChange={isOpen => handleSectionOpenChange('dataStructure', isOpen)}
          onSelect={onDataStructureSelect}
        />

        <ApiCallPagination
          form={form}
          index={index}
          isOpen={isPaginationOpen}
          isDisabled={isDisabled}
          hasError={hasSectionError('pagination')}
          onOpenChange={isOpen => handleSectionOpenChange('pagination', isOpen)}
        />

        {test.connectorType && (
          <ApiCallResponse
            isOpen={isResponseOpen}
            connectorType={test.connectorType}
            status={test.status}
            hasStatus={test.hasStatus}
            onOpenChange={isOpen => handleSectionOpenChange('response', isOpen)}
          />
        )}

        {!isDisabled && (
          <div className="flex justify-end gap-2 pt-1">
            <Button type="button" variant="secondary" onClick={onCancel}>
              {tActions('discard')}
            </Button>
            <Button type="button" onClick={onClose}>
              {tActions('apply')}
            </Button>
          </div>
        )}
      </div>
    </div>
  )
}
