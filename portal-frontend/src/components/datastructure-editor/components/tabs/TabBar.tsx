'use client'

import { EllipsisVertical, Trash2, Undo2, Upload } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactNode } from 'react'

import { MenuItemWithSubtitle } from '@/components/menu-item-with-subtitle/MenuItemWithSubtitle'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'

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
      className={`
        group relative flex items-center px-3 py-2 border-r border-gray-200 cursor-pointer
        transition-colors min-w-0 max-w-48
        ${
          isActive
            ? 'bg-white border-b-white text-gray-900'
            : 'bg-gray-50 hover:bg-gray-100 text-gray-600 hover:text-gray-800'
        }
      `}
      onClick={() => onSelect(session.id)}
    >
      {/* Tab Content */}
      <div className="flex-1 min-w-0 mr-2">
        <span className="text-sm truncate flex items-center">
          <span>{session.name}</span>
          {session.isDirty && <span className="ml-1 text-blue-500">•</span>}
        </span>
      </div>

      {menuItems && (
        <DropdownMenu modal={false}>
          <DropdownMenuTrigger asChild>
            <button
              type="button"
              onClick={event => event.stopPropagation()}
              className="flex-shrink-0 rounded p-1 text-gray-600 hover:bg-gray-200"
              aria-label={t('tabActions', { name: session.name })}
            >
              <EllipsisVertical className="h-3.5 w-3.5" />
            </button>
          </DropdownMenuTrigger>
          {/* Clicks in the menu reach the tab through the portal. */}
          <DropdownMenuContent align="start" onClick={event => event.stopPropagation()}>
            {menuItems}
          </DropdownMenuContent>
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
      {/* Scrollable Tabs Container */}
      {isMultiSessionMode && (
        <div className="flex overflow-x-auto scrollbar-hide">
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
