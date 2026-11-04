import { Globe, Plus } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { Fragment, useEffect, useRef, useState } from 'react'
import { get, useFieldArray, UseFormReturn } from 'react-hook-form'

import { ContentCard } from '@/components/content-card/ContentCard'
import { FooterElement } from '@/components/form/FooterElement'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { NoDataCard } from '@/components/no-data/no-data-card/NoDataCard'
import { SubHeader } from '@/components/page-header/sub-header/SubHeader'
import { InfoBox } from '@/components/text-box/TextBox'
import { Button } from '@/components/ui/button'
import { Separator } from '@/components/ui/separator'
import { EMPTY_PAGINATION, HTTP_METHODS, HTTP_PAGINATION_TYPES, NEXT_LINK_OPTIONS } from '@/const/connectors'
import { hasMessage } from '@/i18n/messageKeys'
import { DatasourceFormDraft } from '@/types/datasources'
import {
  ApiCallSection,
  ApiCallSnapshots,
  CollapsedApiCallSections,
  HttpApiCallForm,
  HttpApiCallsForm,
} from '@/types/httpApiCalls'
import { triggerKeepingServerErrors } from '@/utils/form'

import { ApiCallItem } from './ApiCallItem'

const EMPTY_API_CALL: HttpApiCallForm = {
  name: '',
  method: HTTP_METHODS.GET,
  path: '',
  queryParameters: [],
  headers: [],
  body: '',
  entriesPath: '',
  pagination: EMPTY_PAGINATION,
  dataStructureVersionId: null,
}

type ArrayError = { message?: string; root?: { message?: string } }

const API_TOKEN_NAME_PATH = 'configuration.authentication.name'

const NO_COLLAPSED_SECTIONS: ReadonlySet<ApiCallSection> = new Set()

const apiCallElementId = (fieldId: string) => `api-call-${fieldId}`

// The nearest ancestor that scrolls. A container with overflow auto that grows with its content does not.
const findScrollContainer = (element: HTMLElement) => {
  let parent = element.parentElement
  while (parent) {
    const { overflowY } = getComputedStyle(parent)
    const canScroll = overflowY === 'auto' || overflowY === 'scroll'
    if (canScroll && parent.scrollHeight > parent.clientHeight) return parent
    parent = parent.parentElement
  }
  return null
}

const shiftIndex = (index: number, removedIndex: number) => (index > removedIndex ? index - 1 : index)

const removeEntry = <T,>(entries: ReadonlyMap<number, T>, index: number) => {
  const nextEntries = new Map(entries)
  nextEntries.delete(index)
  return nextEntries
}

const removeEntryAndShift = <T,>(entries: ReadonlyMap<number, T>, removedIndex: number) => {
  const remainingEntries = [...entries].filter(([index]) => index !== removedIndex)
  const shiftedEntries = remainingEntries.map(([index, value]) => [shiftIndex(index, removedIndex), value] as const)
  return new Map(shiftedEntries)
}

interface ApiCallsTabProps {
  form: UseFormReturn<DatasourceFormDraft>
  datasourceId: string
  isConnectorComplete: boolean
  isConnectorChanged: boolean
  isReadOnly?: boolean
  isDatasourceReleased?: boolean
  datasourceTitle: string
  dataStructureName?: string
  dataStructureVersion?: string
  // Key: id of a Data structure version that an API call names. Value: id of its Data structure.
  dataStructureIds: ReadonlyMap<string, string>
  onDataStructureSelect: (versionId: string, dataStructureId: string) => void
  editingApiCalls: ApiCallSnapshots
  collapsedSections: CollapsedApiCallSections
  onEditingApiCallsChange: (editingApiCalls: ApiCallSnapshots) => void
  onCollapsedSectionsChange: (collapsedSections: CollapsedApiCallSections) => void
  onApiCallAdd: () => void
  onApiCallRemove: (index: number) => void
  // Index of an API call to open and scroll to once.
  focusApiCallIndex?: number | null
  onApiCallFocused?: () => void
}

export const ApiCallsTab = (props: ApiCallsTabProps) => {
  const {
    form,
    datasourceId,
    isConnectorComplete,
    isConnectorChanged,
    isReadOnly = false,
    isDatasourceReleased = false,
    datasourceTitle,
    dataStructureName,
    dataStructureVersion,
    dataStructureIds,
    onDataStructureSelect,
    editingApiCalls,
    collapsedSections,
    onEditingApiCallsChange,
    onCollapsedSectionsChange,
    onApiCallAdd,
    onApiCallRemove,
    focusApiCallIndex,
    onApiCallFocused,
  } = props
  const isDisabled = isReadOnly || isDatasourceReleased
  const tApiCalls = useTranslations('datasources.apiCallsTab')
  const tActions = useTranslations('common.actions')
  const t = useTranslations()

  // DatasourceFormDraft types the configuration as a plain record.
  const apiCallsForm = form as unknown as UseFormReturn<HttpApiCallsForm>
  const { fields, append, remove, update } = useFieldArray({
    control: apiCallsForm.control,
    name: 'configuration.apiCalls',
  })

  const [deleteIndex, setDeleteIndex] = useState<number | null>(null)

  const canAdd = !isDisabled
  const arrayError: ArrayError | undefined = get(form.formState.errors, 'configuration.apiCalls')
  const arrayErrorMessage = arrayError?.root?.message ?? arrayError?.message

  const openEditView = (index: number, snapshot: HttpApiCallForm | null) => {
    onEditingApiCallsChange(new Map(editingApiCalls).set(index, snapshot))
    onCollapsedSectionsChange(removeEntry(collapsedSections, index))
  }

  const removeApiCall = (index: number) => {
    onEditingApiCallsChange(removeEntryAndShift(editingApiCalls, index))
    onCollapsedSectionsChange(removeEntryAndShift(collapsedSections, index))
    onApiCallRemove(index)
    remove(index)
    void triggerKeepingServerErrors(apiCallsForm, API_TOKEN_NAME_PATH)
  }

  // getValues returns the live form objects, which change on input.
  const handleEdit = (index: number) => {
    const apiCall = apiCallsForm.getValues(`configuration.apiCalls.${index}`)
    openEditView(index, structuredClone(apiCall))
    const { pagination } = apiCall
    if (
      !isDisabled &&
      pagination.type === HTTP_PAGINATION_TYPES.NEXT_LINK &&
      pagination.nextLinkPath &&
      !NEXT_LINK_OPTIONS.some(option => option.value === pagination.nextLinkPath)
    ) {
      apiCallsForm.setValue(`configuration.apiCalls.${index}.pagination.nextLinkPath`, '', { shouldDirty: true })
    }
  }

  const handleClose = (index: number) => onEditingApiCallsChange(removeEntry(editingApiCalls, index))

  // scrollIntoView would also shift the page layout, whose containers hide their overflow.
  const scrollToApiCall = (fieldId: string) => {
    const element = document.getElementById(apiCallElementId(fieldId))
    const container = element && findScrollContainer(element)
    if (!element || !container) return
    const offset = element.getBoundingClientRect().top - container.getBoundingClientRect().top
    container.scrollTo?.({ top: container.scrollTop + offset })
  }

  // A focused API call that scrolls into view once it shows open.
  const pendingScroll = useRef<{ index: number; fieldId: string } | null>(null)

  useEffect(() => {
    if (focusApiCallIndex === null || focusApiCallIndex === undefined) return
    const field = fields[focusApiCallIndex]
    if (field && editingApiCalls.has(focusApiCallIndex)) {
      scrollToApiCall(field.id)
    } else if (field) {
      pendingScroll.current = { index: focusApiCallIndex, fieldId: field.id }
      handleEdit(focusApiCallIndex)
    }
    onApiCallFocused?.()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [focusApiCallIndex])

  useEffect(() => {
    if (!pendingScroll.current || !editingApiCalls.has(pendingScroll.current.index)) return
    scrollToApiCall(pendingScroll.current.fieldId)
    pendingScroll.current = null
  }, [editingApiCalls])

  const handleCancel = (index: number) => {
    const snapshot = editingApiCalls.get(index)
    if (!snapshot) {
      removeApiCall(index)
      return
    }
    update(index, snapshot)
    void triggerKeepingServerErrors(apiCallsForm, [`configuration.apiCalls.${index}`, API_TOKEN_NAME_PATH])
    handleClose(index)
  }

  const dataStructureIdOf = (index: number) => {
    const versionId = apiCallsForm.getValues(`configuration.apiCalls.${index}.dataStructureVersionId`)
    return (versionId && dataStructureIds.get(versionId)) || null
  }

  const handleCollapsedSectionsChange = (index: number, sections: ReadonlySet<ApiCallSection>) =>
    onCollapsedSectionsChange(new Map(collapsedSections).set(index, sections))

  const handleAdd = () => {
    openEditView(fields.length, null)
    onApiCallAdd()
    append(EMPTY_API_CALL, { focusName: `configuration.apiCalls.${fields.length}.path` })
  }

  const handleConfirmDelete = () => {
    if (deleteIndex === null) return
    removeApiCall(deleteIndex)
    setDeleteIndex(null)
  }

  const deleteName =
    deleteIndex === null
      ? ''
      : apiCallsForm.getValues(`configuration.apiCalls.${deleteIndex}.name`) || tApiCalls('unnamed')

  const addButton = canAdd && (
    <Button type="button" onClick={handleAdd}>
      <Plus />
      {tApiCalls('add')}
    </Button>
  )

  return (
    <div className="flex flex-col gap-6">
      {isDatasourceReleased && !isReadOnly && <InfoBox text={tApiCalls('availableInfo')} />}

      {fields.length === 0 ? (
        <NoDataCard
          icon={<Globe />}
          title={tApiCalls('empty.title')}
          buttonText={canAdd ? tApiCalls('add') : undefined}
          onButtonClick={handleAdd}
        />
      ) : (
        <ContentCard className="h-full overflow-auto" footerElement={<FooterElement />}>
          <SubHeader
            title={tApiCalls('title')}
            subtitle={tApiCalls('count', { count: fields.length })}
            className="pb-4 border-b-1"
            customElement={addButton}
          />
          {arrayErrorMessage && (
            <p className="pt-3 text-sm text-destructive">
              {hasMessage(t, arrayErrorMessage) ? t(arrayErrorMessage) : arrayErrorMessage}
            </p>
          )}
          <div className="flex flex-col pt-3">
            {fields.map((field, index) => (
              <Fragment key={field.id}>
                {index > 0 && <Separator className="my-1" />}
                <div id={apiCallElementId(field.id)}>
                  <ApiCallItem
                    form={apiCallsForm}
                    index={index}
                    datasourceId={datasourceId}
                    isConnectorComplete={isConnectorComplete}
                    isConnectorChanged={isConnectorChanged}
                    isEditing={editingApiCalls.has(index)}
                    collapsedSections={collapsedSections.get(index) ?? NO_COLLAPSED_SECTIONS}
                    isDisabled={isDisabled}
                    datasourceTitle={datasourceTitle}
                    dataStructureName={dataStructureName}
                    dataStructureVersion={dataStructureVersion}
                    dataStructureId={dataStructureIdOf(index)}
                    onDataStructureSelect={(versionId, dataStructureId) => {
                      if (versionId && dataStructureId) onDataStructureSelect(versionId, dataStructureId)
                    }}
                    onEdit={() => handleEdit(index)}
                    onCollapsedSectionsChange={sections => handleCollapsedSectionsChange(index, sections)}
                    onDelete={() => setDeleteIndex(index)}
                    onClose={() => handleClose(index)}
                    onCancel={() => handleCancel(index)}
                  />
                </div>
              </Fragment>
            ))}
          </div>
          {canAdd && (
            <div className="mt-3 border-t pt-3">
              <Button
                type="button"
                variant="ghost"
                className="w-full justify-center text-muted-foreground"
                onClick={handleAdd}
              >
                <Plus />
                {tApiCalls('add')}
              </Button>
            </div>
          )}
        </ContentCard>
      )}

      <WarningModal
        open={deleteIndex !== null}
        title={tApiCalls('delete.title')}
        description={tApiCalls('delete.description', { name: deleteName })}
        confirmButtonTitle={tActions('delete')}
        onOpenChange={isModalOpen => !isModalOpen && setDeleteIndex(null)}
        onDiscard={() => setDeleteIndex(null)}
        onConfirm={handleConfirmDelete}
      />
    </div>
  )
}
