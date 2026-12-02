'use client'
import '@xyflow/react/dist/style.css'

import { JSX, ReactNode } from 'react'

import { cn } from '@/lib/utils'
import type { DatastructureStatusType } from '@/types/datastructures'

import type { VersionInfoSectionProps } from './components/info-panel/VersionInfoSection'
import { MultiSessionLayout } from './components/layout/MultiSessionLayout'
import { ReadOnlyProvider } from './hooks/use-read-only'
import { ActiveSessionState, type ReadOnlyReason, RemoveTabAction, UseMultiSessionReturn } from './types/session'

interface DatastructureEditorProps {
  className?: string
  isReadOnly?: boolean
  isMultiSessionMode?: boolean
  modelSessionManager?: UseMultiSessionReturn
  placeHolder?: JSX.Element
  toolbarActions?: ReactNode
  infoPanelCustomElement?: ReactNode
  isPropertiesPanelInitiallyCollapsed?: boolean
  isElementsSectionInitiallyCollapsed?: boolean
  dataStructureName?: string
  versionName?: string | null
  getVersionName?: (sessionId: string) => string | null
  datastructureId?: string
  canExportDiagram?: boolean
  versionInfoSectionProps?: VersionInfoSectionProps
  savedStatus?: DatastructureStatusType
  activeSessionState?: ActiveSessionState
  onRetry?: () => void
  hasBottomBar?: boolean
  hasEmptyState?: boolean
  isActiveSessionReadOnly?: boolean
  // Why the active version is read-only, for the notice in the properties panel.
  readOnlyReason?: ReadOnlyReason
  onStartEmptyVersion?: () => void
  onDuplicate?: () => void
  getDuplicateAction?: (sessionId: string) => (() => void) | null
  getRemoveAction?: (sessionId: string) => RemoveTabAction | null
}

export const DatastructureEditor = (props: DatastructureEditorProps) => {
  const {
    className,
    isReadOnly = false,
    isMultiSessionMode = true,
    modelSessionManager,
    placeHolder,
    toolbarActions,
    infoPanelCustomElement,
    isPropertiesPanelInitiallyCollapsed,
    isElementsSectionInitiallyCollapsed,
    dataStructureName,
    versionName,
    getVersionName,
    datastructureId,
    canExportDiagram,
    versionInfoSectionProps,
    savedStatus,
    activeSessionState,
    onRetry,
    hasBottomBar,
    hasEmptyState,
    isActiveSessionReadOnly,
    readOnlyReason,
    onStartEmptyVersion,
    onDuplicate,
    getDuplicateAction,
    getRemoveAction,
  } = props
  return (
    <div data-testid="datastructureEditor" className={cn('flex h-full w-full flex-1 flex-col gap-4', className)}>
      <div className="h-full w-full rounded-xl border bg-background overflow-hidden">
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <MultiSessionLayout
            className="rounded-xl"
            externalSessionManager={modelSessionManager}
            isMultiSessionMode={isMultiSessionMode}
            canExportDiagram={canExportDiagram}
            placeHolder={placeHolder}
            toolbarActions={toolbarActions}
            infoPanelCustomElement={infoPanelCustomElement}
            isPropertiesPanelInitiallyCollapsed={isPropertiesPanelInitiallyCollapsed}
            isElementsSectionInitiallyCollapsed={isElementsSectionInitiallyCollapsed}
            dataStructureName={dataStructureName}
            versionName={versionName}
            getVersionName={getVersionName}
            datastructureId={datastructureId}
            versionInfoSectionProps={versionInfoSectionProps}
            savedStatus={savedStatus}
            activeSessionState={activeSessionState}
            onRetry={onRetry}
            hasBottomBar={hasBottomBar}
            hasEmptyState={hasEmptyState}
            isActiveSessionReadOnly={isActiveSessionReadOnly}
            readOnlyReason={readOnlyReason}
            onStartEmptyVersion={onStartEmptyVersion}
            onDuplicate={onDuplicate}
            getDuplicateAction={getDuplicateAction}
            getRemoveAction={getRemoveAction}
          />
        </ReadOnlyProvider>
      </div>
    </div>
  )
}
