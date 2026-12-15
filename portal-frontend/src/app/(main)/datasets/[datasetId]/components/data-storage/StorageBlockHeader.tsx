'use client'

import { Link2, MoreVertical } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { type ReactNode, useId, useRef } from 'react'

import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'

export interface BlockUsage {
  pipelineNames: string[]
  hints: string[]
}

interface StorageBlockHeaderProps {
  title: string
  badges?: ReactNode
  usage?: BlockUsage
  menuLabel: string
  isDisabled: boolean
  isRemoveBlocked?: boolean
  onRemove?: () => void
}

export const StorageBlockHeader = (props: StorageBlockHeaderProps) => {
  const { title, badges, usage, menuLabel, isDisabled, isRemoveBlocked = false, onRemove } = props
  const t = useTranslations('dataStorages.modal')
  const usageId = useId()
  const isRemoveChosenRef = useRef(false)

  const handleMenuCloseAutoFocus = (event: Event) => {
    if (!isRemoveChosenRef.current) return
    event.preventDefault()
    onRemove?.()
  }

  return (
    <div className="flex items-start justify-between gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <h4 className="text-sm font-semibold">{title}</h4>
        {usage && (
          <>
            <Tooltip>
              <TooltipTrigger asChild>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon"
                  className="h-6 w-6"
                  aria-label={t('inUse')}
                  aria-describedby={usageId}
                >
                  <Link2 className="h-4 w-4" />
                </Button>
              </TooltipTrigger>
              <TooltipContent className="flex max-w-sm flex-col gap-1 text-sm">
                <span className="font-semibold">{t('inUse')}</span>
                {usage.pipelineNames.length > 0 && (
                  <span>
                    <span className="opacity-70">{t('usedByPipelines', { count: usage.pipelineNames.length })}</span>{' '}
                    {usage.pipelineNames.join(', ')}
                  </span>
                )}
                {usage.hints.map(hint => (
                  <span key={hint}>{hint}</span>
                ))}
              </TooltipContent>
            </Tooltip>
            <span id={usageId} className="sr-only">
              {usage.pipelineNames.length > 0 &&
                `${t('usedByPipelines', { count: usage.pipelineNames.length })} ${usage.pipelineNames.join(', ')}. `}
              {usage.hints.join(' ')}
            </span>
          </>
        )}
        {badges}
      </div>
      {onRemove && (
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button
              type="button"
              variant="outline"
              size="icon"
              className="h-7 w-7"
              aria-label={menuLabel}
              disabled={isDisabled}
            >
              <MoreVertical className="h-4 w-4" />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" onCloseAutoFocus={handleMenuCloseAutoFocus}>
            <DropdownMenuItem disabled={isRemoveBlocked} onSelect={() => (isRemoveChosenRef.current = true)}>
              {t('remove')}
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      )}
    </div>
  )
}
