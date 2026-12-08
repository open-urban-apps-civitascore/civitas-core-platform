import { RowSelectionState } from '@tanstack/react-table'
import { ChevronDown, Plus } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode, useId, useState } from 'react'
import { UseFormReturn, useWatch } from 'react-hook-form'

import { StatusBadge } from '@/components/status/status-badge/StatusBadge'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { cn } from '@/lib/utils'
import { HttpApiCallsForm } from '@/types/httpApiCalls'
import { getSelectedDatastructureVersion } from '@/utils/datasources'

import { DataModelImportModal } from '../datastructure-tab/DataModelImportModal'
import { useApiCallDataStructureVersion } from './useApiCallDataStructureVersion'

interface ApiCallDataStructureProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  isOpen: boolean
  isDisabled: boolean
  hasError: boolean
  datasourceTitle: string
  // Id of the Data structure of the version that the API call names, null when unknown.
  dataStructureId: string | null
  defaultDataStructureName?: string
  onOpenChange: (isOpen: boolean) => void
  onSelect: (versionId: string | null, dataStructureId: string | null) => void
}

const ROW_CLASS_NAME = 'flex items-center gap-3 px-3 py-2.5 text-sm'

export const ApiCallDataStructure = (props: ApiCallDataStructureProps) => {
  const {
    form,
    index,
    isOpen,
    isDisabled,
    hasError,
    datasourceTitle,
    dataStructureId,
    defaultDataStructureName,
    onOpenChange,
    onSelect,
  } = props
  const t = useTranslations('datasources.apiCallsTab')
  const tActions = useTranslations('common.actions')
  const groupName = useId()
  const [isModalOpen, setIsModalOpen] = useState(false)

  const versionPath = `configuration.apiCalls.${index}.dataStructureVersionId` as const
  const versionId = useWatch({ control: form.control, name: versionPath })

  const { version, name: ownName } = useApiCallDataStructureVersion(dataStructureId, versionId)
  const defaultName = defaultDataStructureName ?? t('dataStructure.unnamedDefault')

  const select = (nextVersionId: string | null, nextDataStructureId: string | null) => {
    form.setValue(versionPath, nextVersionId, { shouldDirty: true, shouldValidate: true })
    onSelect(nextVersionId, nextDataStructureId)
  }

  const handlePick = (selection: RowSelectionState) => {
    const picked = getSelectedDatastructureVersion(selection)
    select(picked.versionId, picked.datastructureId)
    setIsModalOpen(false)
  }

  const summary = versionId
    ? [ownName, version?.version].filter(Boolean).join(' · ')
    : `${defaultName} · ${t('dataStructure.standard')}`

  const radioRow = (isChecked: boolean, onChange: () => void, name: ReactNode, details: ReactNode) => (
    <label className={cn(ROW_CLASS_NAME, isChecked && 'bg-accent', !isDisabled && 'cursor-pointer')}>
      <input
        type="radio"
        name={groupName}
        className="size-4 accent-primary"
        checked={isChecked}
        disabled={isDisabled}
        onChange={onChange}
      />
      <span className="min-w-0 flex-1 truncate font-medium">{name}</span>
      {details}
    </label>
  )

  return (
    <Collapsible
      open={isOpen}
      onOpenChange={onOpenChange}
      className={cn('group/dataStructure rounded-md border px-4 py-3', hasError && 'border-destructive')}
    >
      <CollapsibleTrigger asChild>
        <button type="button" className="flex w-full items-center gap-3 text-left">
          <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('dataStructure.title')}</span>
          <span className="ml-auto truncate text-sm text-muted-foreground">{summary}</span>
          <ChevronDown className="size-4 shrink-0 group-data-[state=open]/dataStructure:rotate-180" />
        </button>
      </CollapsibleTrigger>

      <CollapsibleContent className="flex flex-col gap-3 pt-4">
        <p className="text-sm text-muted-foreground">{t('dataStructure.hint')}</p>
        <div role="radiogroup" aria-label={t('dataStructure.title')} className="divide-y rounded-md border">
          {radioRow(
            !versionId,
            () => select(null, null),
            defaultName,
            <span className="text-muted-foreground">{t('dataStructure.standard')}</span>,
          )}
          {versionId &&
            radioRow(
              true,
              () => undefined,
              ownName,
              version && (
                <>
                  <span className="w-20 font-mono text-xs">{version.version}</span>
                  <StatusBadge status={version.dataStructureVersionStatus} className="shrink-0" />
                </>
              ),
            )}
          {!isDisabled && (
            <button
              type="button"
              className={cn(ROW_CLASS_NAME, 'w-full text-left text-muted-foreground hover:bg-accent')}
              onClick={() => setIsModalOpen(true)}
            >
              <Plus className="size-4" />
              {t('dataStructure.other')}
            </button>
          )}
        </div>
      </CollapsibleContent>

      <DataModelImportModal
        datasourceTitle={datasourceTitle}
        open={isModalOpen}
        selectedVersion={versionId && dataStructureId ? `${dataStructureId}/${versionId}` : null}
        title={t('dataStructure.pickerTitle')}
        confirmButtonTitle={tActions('apply')}
        onSelectVersion={handlePick}
        onOpenChange={() => setIsModalOpen(false)}
      />
    </Collapsible>
  )
}
