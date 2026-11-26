'use client'

import { Loader2 } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { Button } from '@/components/ui/button'

import { useCanvasActions } from '../../hooks/use-canvas-actions'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'
import { AddElementIcon } from '../bottom-bar/AddElementIcon'
import { ImportMenu } from '../bottom-bar/ImportMenu'

interface EmptyCanvasStateProps {
  onAddElement: (elementType: ElementType) => void
}

export const EmptyCanvasState = (props: EmptyCanvasStateProps) => {
  const { onAddElement } = props
  const t = useTranslations('datastructureEditor.emptyCanvas')
  const { isReadOnly } = useReadOnly()
  const { onImportFileClick } = useCanvasActions()

  const addElementButton = (elementType: ElementType, label: string) => (
    <Button type="button" variant="outline" onClick={() => onAddElement(elementType)}>
      <AddElementIcon elementType={elementType} />
      {label}
    </Button>
  )

  if (isReadOnly) {
    return (
      <div className="pointer-events-auto flex w-full max-w-md flex-col items-center gap-2 px-4 text-center">
        <h3 className="text-lg font-semibold text-gray-700">{t('title')}</h3>
        <p className="text-sm text-muted-foreground">{t('readOnlyDescription')}</p>
      </div>
    )
  }

  return (
    <div className="pointer-events-auto flex w-full max-w-md flex-col items-center gap-2 px-4 text-center">
      <h3 className="text-lg font-semibold text-gray-700">{t('title')}</h3>
      <p className="mb-2 text-sm text-muted-foreground">{t('description')}</p>
      <div className="w-full">
        <ImportMenu
          onImportFile={onImportFileClick}
          renderTrigger={({ isLoading, isDisabled }) => (
            <Button type="button" variant="outline" disabled={isDisabled} className="w-full">
              {isLoading && <Loader2 className="animate-spin" />}
              {t('import')}
            </Button>
          )}
        />
      </div>
      <div className="grid w-full grid-cols-2 gap-2">
        {addElementButton('class', t('addClass'))}
        {addElementButton('enumeration', t('addEnumeration'))}
      </div>
    </div>
  )
}
