'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useTranslations } from 'next-intl'
import { useId, useState } from 'react'
import { useForm } from 'react-hook-form'

import {
  useDuplicateDatastructureVersion,
  useDuplicateDatastructureVersionAsDatastructure,
} from '@/app/services/api/datastructures/versions/clientRequests'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { useDatastructurePermissions } from '@/hooks/use-datastructure-permissions'
import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import {
  Datastructure,
  DatastructureCreateFormData,
  DatastructureCreateFormSchema,
  DatastructuresListData,
  DatastructureVersion,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { duplicationErrorMessage, nextVersionNumber, versionLabel } from '@/utils/datastructures'

import { VersionJumpSelector } from '../version-jump/VersionJumpSelector'
import { CREATE_AS, type CreateAs, type CreateAsOption, CreateAsSelector } from './CreateAsSelector'
import { duplicationOptionsOf } from './duplicationOptions'
import { NewDatastructureFields } from './NewDatastructureFields'
import { SourceVersionDetails } from './SourceVersionDetails'

export interface DuplicateModalProps {
  datastructure: DatastructuresListData
  initialSourceVersionId: string
  onClose: () => void
  onVersionCreated: (version: DatastructureVersion) => void
  onDatastructureCreated: (datastructure: Datastructure) => void
}

export const DuplicateModal = (props: DuplicateModalProps) => {
  const { datastructure, initialSourceVersionId, onClose, onVersionCreated, onDatastructureCreated } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tVersionSelection = useTranslations('datastructureEditor.versionSelection')
  const tVersions = useTranslations('datastructureVersions')
  const tActions = useTranslations('common.actions')
  const tCommon = useTranslations('common')
  const basedOnLabelId = useId()
  const newDatastructureFormId = useId()
  const { canEdit } = useDatastructurePermissions(datastructure)
  const { hasPermissionInScope } = usePermissions()
  const options = duplicationOptionsOf({
    canEdit,
    canCreateDatastructure: hasPermissionInScope(PERMISSION_NAMES.DATASTRUCTURE_CREATE, ASSIGNMENT_SCOPE_TYPES.TENANT),
    type: datastructure.type,
  })
  const duplicateVersion = useDuplicateDatastructureVersion()
  const duplicateAsDatastructure = useDuplicateDatastructureVersionAsDatastructure()
  const [sourceVersionId, setSourceVersionId] = useState(initialSourceVersionId)
  const [createAs, setCreateAs] = useState<CreateAs>(
    options.isNewVersionShown && !options.isNewVersionDisabled ? CREATE_AS.NEW_VERSION : CREATE_AS.NEW_DATASTRUCTURE,
  )
  const [versionIncrement, setVersionIncrement] = useState<VersionIncrement>(VERSION_INCREMENTS.MINOR)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const form = useForm<DatastructureCreateFormData>({
    resolver: zodResolver(DatastructureCreateFormSchema),
    defaultValues: { name: t('copyName', { name: datastructure.name }), description: '' },
  })
  const isPending = duplicateVersion.isPending || duplicateAsDatastructure.isPending
  const isNewVersion = createAs === CREATE_AS.NEW_VERSION

  const sourceVersion = datastructure.versions.find(version => version.id === sourceVersionId)
  const latestVersionId = datastructure.versions.find(version => version.versionNumber !== null)?.id
  const labelOf = (version: DatastructuresListData) => versionLabel(version.versionNumber, tCommon('status.DRAFT'))
  const allVersionNumbers = datastructure.versions.map(version => version.versionNumber)
  const versionNumbers = allVersionNumbers.filter((versionNumber): versionNumber is string => versionNumber !== null)
  const nextMajorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MAJOR)
  const nextMinorVersion = nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MINOR, sourceVersion?.versionNumber)
  const sourceEndpoint = `/datastructures/${datastructure.id}/versions/${sourceVersionId}`

  const newVersionOption: CreateAsOption = {
    value: CREATE_AS.NEW_VERSION,
    name: t('newVersion'),
    description: t('newVersionDescription', { name: datastructure.name }),
    isDisabled: options.isNewVersionDisabled,
  }
  const newDatastructureOption: CreateAsOption = {
    value: CREATE_AS.NEW_DATASTRUCTURE,
    name: t('newDatastructure'),
    description: t('newDatastructureDescription', { name: datastructure.name }),
    isDisabled: false,
  }
  const createAsOptions = [
    ...(options.isNewVersionShown ? [newVersionOption] : []),
    ...(options.isNewDatastructureShown ? [newDatastructureOption] : []),
  ]

  const handleSourceVersionChange = (versionId: string) => {
    setSourceVersionId(versionId)
    setErrorMessage(null)
  }

  const handleCreateAsChange = (value: CreateAs) => {
    setCreateAs(value)
    setErrorMessage(null)
  }

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const handleCreateVersion = async () => {
    setErrorMessage(null)
    try {
      const response = await duplicateVersion.mutateAsync({
        data: { versionIncrement },
        endpoint: `${sourceEndpoint}/duplicate`,
      })
      onVersionCreated(response.data)
      onClose()
    } catch (error) {
      setErrorMessage(duplicationErrorMessage(error, tVersions))
    }
  }

  const handleCreateDatastructure = async (data: DatastructureCreateFormData) => {
    setErrorMessage(null)
    try {
      const response = await duplicateAsDatastructure.mutateAsync({
        data,
        endpoint: `${sourceEndpoint}/duplicate-as-datastructure`,
      })
      onDatastructureCreated(response.data)
      onClose()
    } catch (error) {
      setErrorMessage(duplicationErrorMessage(error, tVersions))
    }
  }

  return (
    <Dialog open onOpenChange={handleOpenChange}>
      <DialogContent data-testid="duplicateModal" aria-describedby={undefined} className="pb-4 sm:max-w-xl">
        <DialogHeader className="-mx-6 border-b px-6 pb-4">
          <DialogTitle>{t('title')}</DialogTitle>
        </DialogHeader>
        <div className="flex flex-col gap-3">
          <span id={basedOnLabelId} className="text-sm font-medium">
            {t('basedOn')}
          </span>
          <Select value={sourceVersionId} onValueChange={handleSourceVersionChange} disabled={isPending}>
            <SelectTrigger aria-labelledby={basedOnLabelId} className="w-full">
              <SelectValue>{sourceVersion && labelOf(sourceVersion)}</SelectValue>
              {sourceVersion && (
                <span className="ml-auto flex items-center gap-2">
                  <SourceVersionDetails version={sourceVersion} isLatest={sourceVersion.id === latestVersionId} />
                </span>
              )}
            </SelectTrigger>
            <SelectContent>
              {datastructure.versions.map(version => (
                <SelectItem
                  key={version.id}
                  value={version.id}
                  suffix={<SourceVersionDetails version={version} isLatest={version.id === latestVersionId} />}
                >
                  {labelOf(version)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>
        <CreateAsSelector
          value={createAs}
          options={createAsOptions}
          onChange={handleCreateAsChange}
          isDisabled={isPending}
        />
        {isNewVersion ? (
          <VersionJumpSelector
            value={versionIncrement}
            onChange={setVersionIncrement}
            nextMajorVersion={nextMajorVersion}
            nextMinorVersion={nextMinorVersion}
            isDisabled={isPending}
          />
        ) : (
          <NewDatastructureFields
            formId={newDatastructureFormId}
            form={form}
            onSubmit={handleCreateDatastructure}
            isDisabled={isPending}
          />
        )}
        {errorMessage && (
          <p role="alert" className="text-sm text-destructive">
            {errorMessage}
          </p>
        )}
        <DialogFooter className="-mx-6 items-center border-t px-6 pt-4 sm:justify-between">
          <span className="text-sm text-gray-600">
            {isNewVersion ? tVersionSelection('draftHint') : t('datastructureDraftHint')}
          </span>
          <div className="flex gap-2">
            <Button data-testid="discardButton" type="button" variant="outline" disabled={isPending} onClick={onClose}>
              {tActions('cancel')}
            </Button>
            {isNewVersion ? (
              <Button data-testid="confirmButton" type="button" disabled={isPending} onClick={handleCreateVersion}>
                {tVersionSelection('createVersion')}
              </Button>
            ) : (
              <Button data-testid="confirmButton" type="submit" form={newDatastructureFormId} disabled={isPending}>
                {t('createDatastructure')}
              </Button>
            )}
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
