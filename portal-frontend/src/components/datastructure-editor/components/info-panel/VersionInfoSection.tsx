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

const usageKeyOf = (isInUse: boolean, isInUseByReleased: boolean) => {
  if (isInUseByReleased) return 'inUseByReleased'
  if (isInUse) return 'inUse'
  return 'notInUse'
}

const DESCRIPTION_ERROR_ID = 'version-info-description-error'

// Without a callback the field is read-only.
export interface VersionInfoSectionProps {
  // Shown only where the page does not name the data structure, like the data source tab.
  datastructureName?: string
  version: string | null
  description: string
  // Shown below the description, e.g. after a failed save.
  descriptionError?: string
  status: DatastructureStatusType
  // The text of the origin, e.g. a repository name.
  origin?: string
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
    descriptionError,
    status,
    origin,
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
  const usageLabel = t(usageKeyOf(isInUse, isInUseByReleased))

  return (
    <section className="flex flex-col gap-4 p-4" data-testid="versionInfoSection">
      <h3 className="pr-6 text-sm font-semibold">{t('title')}</h3>

      {datastructureName && (
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="version-info-datastructure" className="font-semibold">
            {t('datastructure')}
          </Label>
          <div id="version-info-datastructure" className="truncate text-sm" title={datastructureName}>
            {datastructureName}
          </div>
        </div>
      )}

      <div className="flex flex-col gap-1.5">
        <Label htmlFor="version-info-version" className="font-semibold">
          {t('version')}
        </Label>
        <div id="version-info-version" className="text-sm">
          {version ?? t('draft')}
        </div>
      </div>

      <div className="flex flex-col gap-1.5">
        <Label htmlFor="version-info-description" className="gap-0 font-semibold">
          {t('description')}
          {/* Required for the status Available. */}
          {!isDescriptionDisabled && <span className="ml-1 text-red-500">*</span>}
        </Label>
        <Textarea
          id="version-info-description"
          // An editable description grows with its text.
          className={isDescriptionDisabled ? 'h-16 resize-none field-sizing-fixed' : undefined}
          value={description}
          maxLength={MAX_DESCRIPTION_LENGTH}
          placeholder={t('descriptionPlaceholder')}
          disabled={isDescriptionDisabled}
          aria-invalid={!!descriptionError}
          aria-describedby={descriptionError ? DESCRIPTION_ERROR_ID : undefined}
          onChange={event => onDescriptionChange?.(event.target.value)}
        />
        {descriptionError && (
          <p id={DESCRIPTION_ERROR_ID} className="text-sm text-destructive">
            {descriptionError}
          </p>
        )}
        <span className="self-end text-xs text-muted-foreground">
          {description.length}/{MAX_DESCRIPTION_LENGTH}
        </span>
      </div>

      <div className="flex flex-col gap-1.5">
        <span className="text-sm font-semibold">{t('status')}</span>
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

      {origin && (
        <div className="flex flex-col gap-1.5">
          <span className="text-sm font-semibold">{t('origin')}</span>
          <span className="text-sm" data-testid="versionOrigin">
            {origin}
          </span>
        </div>
      )}
    </section>
  )
}
