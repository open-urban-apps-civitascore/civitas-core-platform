'use client'

import { MoreVertical, X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { type ReactNode, useRef } from 'react'

import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'

import { type StorageUsage, UsageIndicator } from './UsageIndicator'

interface StorageBlockHeaderProps {
  title: string
  badges?: ReactNode
  usage?: StorageUsage
  menuLabel: string
  removeLabel: string
  isRemoveInMenu: boolean
  isDisabled: boolean
  isRemoveBlocked?: boolean
  onRemove?: (trigger: HTMLButtonElement) => void
}

export const StorageBlockHeader = (props: StorageBlockHeaderProps) => {
  const {
    title,
    badges,
    usage,
    menuLabel,
    removeLabel,
    isRemoveInMenu,
    isDisabled,
    isRemoveBlocked = false,
    onRemove,
  } = props
  const t = useTranslations('dataStorages.modal')
  const isRemoveChosenRef = useRef(false)
  const menuButtonRef = useRef<HTMLButtonElement>(null)

  const handleMenuCloseAutoFocus = (event: Event) => {
    if (!isRemoveChosenRef.current) return
    isRemoveChosenRef.current = false
    event.preventDefault()
    if (menuButtonRef.current) onRemove?.(menuButtonRef.current)
  }

  return (
    <div className="flex items-start justify-between gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <h4 className="text-sm font-semibold">{title}</h4>
        {usage && <UsageIndicator usage={usage} />}
        {badges}
      </div>
      {onRemove && !isRemoveInMenu && (
        <Button
          type="button"
          variant="link"
          className="h-auto gap-1 p-0"
          aria-label={removeLabel}
          disabled={isDisabled}
          onClick={event => onRemove(event.currentTarget)}
        >
          <X className="h-4 w-4" />
          {t('remove')}
        </Button>
      )}
      {onRemove && isRemoveInMenu && (
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button
              ref={menuButtonRef}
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
