'use client'

import { Link } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { StatusDropdown } from '@/components/status/status-dropdown/StatusDropdown'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { cn } from '@/lib/utils'
import { MAX_DESCRIPTION_LENGTH } from '@/types/common'
import { DATASTRUCTURE_STATUS_TYPES, type DatastructureStatusType } from '@/types/datastructures'

// Without a callback the field is read-only.
export interface VersionInfoSectionProps {
  // Only for a caller that does not show the data structure elsewhere, like the data source tab.
  datastructureName?: string
  version: string | null
  description: string
  status: DatastructureStatusType
  isInUse: boolean
  isInUseByReleased: boolean
  onDescriptionChange?: (description: string) => void
  onStatusChange?: (status: DatastructureStatusType) => void
  isDescriptionReadOnly?: boolean
  isStatusReadOnly?: boolean
  statusOptions?: readonly DatastructureStatusType[]
  canStage?: boolean
  canRelease?: boolean
  availableHint?: string
}

export const VersionInfoSection = (props: VersionInfoSectionProps) => {
  const {
    datastructureName,
    version,
    description,
    status,
    isInUse,
    isInUseByReleased,
    onDescriptionChange,
    onStatusChange,
    isDescriptionReadOnly = false,
    isStatusReadOnly = false,
    statusOptions = Object.values(DATASTRUCTURE_STATUS_TYPES),
    canStage,
    canRelease,
    availableHint,
  } = props
  const t = useTranslations('datastructureEditor.versionInfo')
  const isDescriptionDisabled = isDescriptionReadOnly || !onDescriptionChange
  const usageLabel = isInUseByReleased ? t('inUseByReleased') : isInUse ? t('inUse') : t('notInUse')

  return (
    <section className="flex flex-col gap-4 p-4" data-testid="versionInfoSection">
      <h3 className="pr-6 text-sm font-semibold">{t('title')}</h3>

      {datastructureName && (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="version-info-datastructure" className="font-normal text-muted-foreground">
            {t('datastructure')}
          </Label>
          <div
            id="version-info-datastructure"
            className="truncate rounded-md bg-gray-100 px-3 py-2 text-sm font-semibold"
            title={datastructureName}
          >
            {datastructureName}
          </div>
        </div>
      )}

      <div className="flex flex-col gap-1.5">
        <Label htmlFor="version-info-version" className="font-normal text-muted-foreground">
          {t('version')}
        </Label>
        <div id="version-info-version" className="rounded-md bg-gray-100 px-3 py-2 text-sm font-semibold">
          {version ?? t('draft')}
        </div>
      </div>

      <div className="flex flex-col gap-1.5">
        <Label htmlFor="version-info-description" className="font-normal text-muted-foreground">
          {t('description')}
        </Label>
        <Textarea
          id="version-info-description"
          value={description}
          maxLength={MAX_DESCRIPTION_LENGTH}
          placeholder={t('descriptionPlaceholder')}
          disabled={isDescriptionDisabled}
          onChange={event => onDescriptionChange?.(event.target.value)}
        />
        <span className="self-end text-xs text-muted-foreground">
          {description.length}/{MAX_DESCRIPTION_LENGTH}
        </span>
      </div>

      <div className="flex flex-col gap-1.5">
        <span className="text-sm text-muted-foreground">{t('status')}</span>
        <div className="flex items-center gap-2">
          <StatusDropdown
            status={status}
            onStatusChange={newStatus => onStatusChange?.(newStatus)}
            statusOptions={statusOptions}
            canStage={canStage}
            canRelease={canRelease}
            availableHint={availableHint}
            isReadOnly={isStatusReadOnly || !onStatusChange}
          />
          <Tooltip>
            <TooltipTrigger asChild>
              <span
                role="img"
                aria-label={usageLabel}
                className={cn(
                  'flex h-9 w-9 items-center justify-center rounded-md border',
                  isInUse || isInUseByReleased ? 'border-primary text-primary' : 'text-muted-foreground',
                )}
              >
                <Link className="h-4 w-4" />
              </span>
            </TooltipTrigger>
            <TooltipContent>{usageLabel}</TooltipContent>
          </Tooltip>
        </div>
      </div>
    </section>
  )
}
