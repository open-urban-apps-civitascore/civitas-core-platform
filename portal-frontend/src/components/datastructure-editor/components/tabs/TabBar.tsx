'use client'

import { ChevronLeft, ChevronRight, EllipsisVertical, Trash2, Undo2, Upload } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode, useEffect, useRef } from 'react'

import { MenuItemWithSubtitle } from '@/components/menu-item-with-subtitle/MenuItemWithSubtitle'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { cn } from '@/lib/utils'

import { useHorizontalScroll } from '../../hooks/use-horizontal-scroll'
import type { DatastructureDiagram, MergeStructurePayload } from '../../types/diagram'
import type { DiagramSession, RemoveTabAction } from '../../types/session'
import { ImportMenu } from './ImportMenu'
import { NewVersionMenu } from './NewVersionMenu'

interface TabProps {
  session: DiagramSession
  isActive: boolean
  menuItems: ReactNode
  onSelect: (sessionId: string) => void
}

const Tab: React.FC<TabProps> = props => {
  const { session, isActive, menuItems, onSelect } = props
  const t = useTranslations('datastructureEditor')

  return (
    <div
      className={cn(
        'flex flex-shrink-0 items-center rounded-t-md border-x border-t border-b-2 transition-colors',
        isActive
          ? 'border-x-gray-200 border-t-gray-200 border-b-primary bg-white'
          : 'border-transparent hover:bg-gray-100',
      )}
    >
      <button
        type="button"
        aria-current={isActive ? 'true' : undefined}
        onClick={() => onSelect(session.id)}
        className={cn(
          'flex items-center px-3 py-2 text-sm',
          isActive ? 'font-semibold text-gray-900' : 'text-gray-600 hover:text-gray-800',
        )}
      >
        {/* The invisible bold copy keeps the width the same in both states. */}
        <span
          data-label={session.name}
          className="flex max-w-40 flex-col after:invisible after:h-0 after:overflow-hidden after:font-semibold after:content-[attr(data-label)]"
        >
          <span className="truncate">{session.name}</span>
        </span>
        {session.isDirty && (
          <>
            <span aria-hidden="true" className="ml-1 text-primary">
              •
            </span>
            <span className="sr-only">{t('unsavedTab')}</span>
          </>
        )}
      </button>

      {menuItems && (
        <DropdownMenu modal={false}>
          <DropdownMenuTrigger asChild>
            <button
              type="button"
              className="mr-2 flex-shrink-0 rounded p-1 text-gray-500 hover:bg-gray-200"
              aria-label={t('tabActions', { name: session.name })}
            >
              <EllipsisVertical className="h-3.5 w-3.5" />
            </button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="start">{menuItems}</DropdownMenuContent>
        </DropdownMenu>
      )}
    </div>
  )
}

interface TabBarProps {
  sessions: DiagramSession[]
  activeSessionId: string | null
  isMultiSessionMode: boolean
  isActiveSessionLoaded: boolean
  isNewVersionDisabled: boolean
  onStartEmptyVersion?: () => void
  onSelectSession: (sessionId: string) => void
  onImportClick?: () => void
  onExportSession?: (sessionId: string) => void
  getRemoveAction?: (sessionId: string) => RemoveTabAction | null
  isRemoveDisabled: boolean
  getSessionDiagram: (sessionId: string) => DatastructureDiagram | null
  mergeStructureIntoSession: (sessionId: string, payload: MergeStructurePayload) => boolean
}

export const TabBar: React.FC<TabBarProps> = props => {
  const {
    sessions,
    activeSessionId,
    isMultiSessionMode,
    isActiveSessionLoaded,
    isNewVersionDisabled,
    onStartEmptyVersion,
    onSelectSession,
    onImportClick,
    onExportSession,
    getRemoveAction,
    isRemoveDisabled,
    getSessionDiagram,
    mergeStructureIntoSession,
  } = props
  const t = useTranslations('datastructureEditor')
  const hasTabMenu = Boolean(onExportSession || getRemoveAction)
  const tabGroup = useRef<HTMLDivElement>(null)
  const { canScrollLeft, canScrollRight, scrollByPage } = useHorizontalScroll(tabGroup, sessions)

  useEffect(() => {
    tabGroup.current?.querySelector('[aria-current="true"]')?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' })
  }, [activeSessionId])

  const menuItemsOf = (session: DiagramSession) => {
    const removeAction = getRemoveAction?.(session.id)
    return (
      <>
        {onExportSession && (
          <MenuItemWithSubtitle
            icon={Upload}
            title={t('export.menuTitle')}
            subtitle={t('export.menuSubtitle')}
            isDisabled={!session.isLoaded}
            onSelect={() => onExportSession(session.id)}
          />
        )}
        {removeAction && (
          <>
            {onExportSession && <DropdownMenuSeparator />}
            <MenuItemWithSubtitle
              icon={removeAction.kind === 'delete' ? Trash2 : Undo2}
              title={t(`tabMenu.${removeAction.kind}Title`)}
              subtitle={t(`tabMenu.${removeAction.kind}Subtitle`)}
              isDisabled={isRemoveDisabled}
              isDestructive={removeAction.kind === 'delete'}
              onSelect={removeAction.onSelect}
            />
          </>
        )}
      </>
    )
  }

  return (
    <div className="flex items-center bg-gray-50 border-b border-gray-200 overflow-hidden min-h-[38px]">
      {onStartEmptyVersion && (
        <div className="flex-shrink-0 px-2">
          <NewVersionMenu isDisabled={isNewVersionDisabled} onStartEmptyVersion={onStartEmptyVersion} />
        </div>
      )}
      {isMultiSessionMode && canScrollLeft && (
        <button
          type="button"
          onClick={() => scrollByPage('left')}
          className="flex-shrink-0 self-stretch px-1 text-gray-600 hover:bg-gray-100"
          aria-label={t('scrollTabsLeft')}
        >
          <ChevronLeft className="h-4 w-4" />
        </button>
      )}
      {/* Scrollable Tabs Container */}
      {isMultiSessionMode && (
        <div
          ref={tabGroup}
          role="group"
          aria-label={t('versionTabs')}
          className="flex min-w-0 overflow-x-auto [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
        >
          {sessions.map(session => (
            <Tab
              key={session.id}
              session={session}
              isActive={session.id === activeSessionId}
              menuItems={hasTabMenu && menuItemsOf(session)}
              onSelect={onSelectSession}
            />
          ))}
        </div>
      )}
      {isMultiSessionMode && canScrollRight && (
        <button
          type="button"
          onClick={() => scrollByPage('right')}
          className="flex-shrink-0 self-stretch px-1 text-gray-600 hover:bg-gray-100"
          aria-label={t('scrollTabsRight')}
        >
          <ChevronRight className="h-4 w-4" />
        </button>
      )}

      {/* Fill remaining space */}
      <div className="flex-1 bg-gray-50" />

      {/* Actions */}
      <div className="flex items-center gap-1 px-2">
        {/* A file and the standard structures share one menu: both bring a structure in. */}
        <ImportMenu
          onImportFile={onImportClick}
          isDisabled={!isActiveSessionLoaded}
          getSessionDiagram={getSessionDiagram}
          mergeStructureIntoSession={mergeStructureIntoSession}
        />
      </div>
    </div>
  )
}
