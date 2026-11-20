'use client'
import '@xyflow/react/dist/style.css'

import { JSX, ReactNode } from 'react'

import { cn } from '@/lib/utils'

import { MultiSessionLayout } from './components/layout/MultiSessionLayout'
import { ReadOnlyProvider } from './hooks/use-read-only'
import { RemoveTabAction, UseMultiSessionReturn } from './types/session'

interface DatastructureEditorProps {
  className?: string
  isReadOnly?: boolean
  isMultiSessionMode?: boolean
  modelSessionManager?: UseMultiSessionReturn
  placeHolder?: JSX.Element
  toolbarContent?: ReactNode
  onImportFromDatastructure?: () => void
  dataStructureName?: string
  versionName?: string | null
  getVersionName?: (sessionId: string) => string | null
  datastructureId?: string
  canExportDiagram?: boolean
  canvasFallback?: ReactNode
  isActiveSessionReadOnly?: boolean
  onStartEmptyVersion?: () => void
  getRemoveAction?: (sessionId: string) => RemoveTabAction | null
}

export const DatastructureEditor = (props: DatastructureEditorProps) => {
  const {
    className,
    isReadOnly = false,
    isMultiSessionMode = true,
    modelSessionManager,
    placeHolder,
    toolbarContent,
    onImportFromDatastructure,
    dataStructureName,
    versionName,
    getVersionName,
    datastructureId,
    canExportDiagram,
    canvasFallback,
    isActiveSessionReadOnly,
    onStartEmptyVersion,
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
            toolbarContent={toolbarContent}
            onImportFromDatastructure={onImportFromDatastructure}
            dataStructureName={dataStructureName}
            versionName={versionName}
            getVersionName={getVersionName}
            datastructureId={datastructureId}
            canvasFallback={canvasFallback}
            isActiveSessionReadOnly={isActiveSessionReadOnly}
            onStartEmptyVersion={onStartEmptyVersion}
            getRemoveAction={getRemoveAction}
          />
        </ReadOnlyProvider>
      </div>
    </div>
  )
}
