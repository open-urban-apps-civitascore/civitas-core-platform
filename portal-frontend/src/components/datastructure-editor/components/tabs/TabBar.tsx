'use client'

import { Download, X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useCallback } from 'react'

import { Button } from '@/components/ui/button'

import type { DatastructureDiagram, MergeStructurePayload } from '../../types/diagram'
import type { DiagramSession } from '../../types/session'
import { ImportMenu } from './ImportMenu'
import { NewVersionMenu } from './NewVersionMenu'

interface TabProps {
  session: DiagramSession
  isActive: boolean
  canClose: boolean
  onSelect: (sessionId: string) => void
  onClose: (sessionId: string) => void
}

const Tab: React.FC<TabProps> = props => {
  const { session, isActive, onSelect, onClose, canClose } = props

  const handleClose = useCallback(
    (e: React.MouseEvent) => {
      e.stopPropagation()
      onClose(session.id)
    },
    [session.id, onClose],
  )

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

      {/* Close Button */}
      {canClose && (
        <button
          onClick={handleClose}
          className="flex-shrink-0 p-1 rounded hover:bg-gray-200 opacity-0 group-hover:opacity-100 transition-opacity"
          title="Close tab"
        >
          <X className="h-3 w-3" />
        </button>
      )}
    </div>
  )
}

interface TabBarProps {
  sessions: DiagramSession[]
  activeSessionId: string | null
  isMultiSessionMode: boolean
  isActiveSessionLoaded: boolean
  canCloseSessions: boolean
  isNewVersionDisabled: boolean
  onStartEmptyVersion?: () => void
  onSelectSession: (sessionId: string) => void
  onCloseSession: (sessionId: string) => void
  onImportClick?: () => void
  onExportClick?: () => void
  getSessionDiagram: (sessionId: string) => DatastructureDiagram | null
  mergeStructureIntoSession: (sessionId: string, payload: MergeStructurePayload) => boolean
}

export const TabBar: React.FC<TabBarProps> = props => {
  const {
    sessions,
    activeSessionId,
    isMultiSessionMode,
    isActiveSessionLoaded,
    canCloseSessions,
    isNewVersionDisabled,
    onStartEmptyVersion,
    onSelectSession,
    onCloseSession,
    onImportClick,
    onExportClick,
    getSessionDiagram,
    mergeStructureIntoSession,
  } = props
  const t = useTranslations('datastructureEditor')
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
              onSelect={onSelectSession}
              onClose={onCloseSession}
              canClose={canCloseSessions}
            />
          ))}
        </div>
      )}

      {/* Fill remaining space */}
      <div className="flex-1 bg-gray-50" />

      {/* Actions (Import & Export) */}
      <div className="flex items-center gap-1 px-2">
        {/* A file and the standard structures share one menu: both bring a structure in. */}
        <ImportMenu
          onImportFile={onImportClick}
          isDisabled={!isActiveSessionLoaded}
          getSessionDiagram={getSessionDiagram}
          mergeStructureIntoSession={mergeStructureIntoSession}
        />
        {onExportClick && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={onExportClick}
            disabled={!isActiveSessionLoaded}
            className="h-8 px-2 text-xs font-normal text-gray-700 hover:text-gray-900"
            title={t('export.file')}
          >
            <Download className="h-3.5 w-3.5 mr-1 text-gray-600" />
            <span>{t('export.title')}</span>
          </Button>
        )}
      </div>
    </div>
  )
}
