'use client'

import { LucideIcon } from 'lucide-react'

import { DropdownMenuItem } from '@/components/ui/dropdown-menu'

interface MenuItemWithSubtitleProps {
  icon: LucideIcon
  title: string
  subtitle: string
  isDisabled?: boolean
  isDestructive?: boolean
  onSelect: () => void
}

export const MenuItemWithSubtitle = (props: MenuItemWithSubtitleProps) => {
  const { icon: Icon, title, subtitle, isDisabled = false, isDestructive = false, onSelect } = props

  return (
    <DropdownMenuItem
      variant={isDestructive ? 'destructive' : 'default'}
      disabled={isDisabled}
      onSelect={onSelect}
      className="items-start gap-3"
    >
      <Icon className="mt-0.5" />
      <span className="flex flex-col">
        <span className={isDestructive ? undefined : 'font-semibold'}>{title}</span>
        <span className="text-xs text-muted-foreground">{subtitle}</span>
      </span>
    </DropdownMenuItem>
  )
}
