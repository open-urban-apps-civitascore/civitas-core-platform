'use client'

import { ChevronDown, Copy, File, Plus } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { MenuItemWithSubtitle } from '@/components/menu-item-with-subtitle/MenuItemWithSubtitle'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'

interface NewVersionMenuProps {
  isDisabled: boolean
  onDuplicate?: () => void
  onStartEmptyVersion?: () => void
}

export const NewVersionMenu = (props: NewVersionMenuProps) => {
  const { isDisabled, onDuplicate, onStartEmptyVersion } = props
  const t = useTranslations('datastructureEditor.newVersion')

  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger asChild>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          disabled={isDisabled}
          className="gap-0 p-0 hover:bg-transparent"
          data-testid="newVersionButton"
        >
          <span className="flex h-8 items-center gap-1.5 rounded-l-md border bg-background px-2.5 hover:bg-accent">
            <Plus />
            {t('title')}
          </span>
          <span className="flex h-8 items-center rounded-r-md border border-primary bg-background px-1.5 text-primary hover:bg-accent">
            <ChevronDown data-testid="newVersionChevron" />
          </span>
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start">
        {onDuplicate && (
          <MenuItemWithSubtitle
            icon={Copy}
            title={t('duplicate')}
            subtitle={t('duplicateSubtitle')}
            onSelect={onDuplicate}
          />
        )}
        {onStartEmptyVersion && (
          <MenuItemWithSubtitle
            icon={File}
            title={t('startEmpty')}
            subtitle={t('startEmptySubtitle')}
            onSelect={onStartEmptyVersion}
          />
        )}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
