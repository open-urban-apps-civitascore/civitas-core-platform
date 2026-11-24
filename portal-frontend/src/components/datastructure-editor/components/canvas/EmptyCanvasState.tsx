'use client'

import { useTranslations } from 'next-intl'

import { Button } from '@/components/ui/button'

import { useCanvasActions } from '../../hooks/use-canvas-actions'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'
import { AddElementIcon } from '../bottom-bar/AddElementIcon'

interface EmptyCanvasStateProps {
  onAddElement: (elementType: ElementType) => void
}

export const EmptyCanvasState = (props: EmptyCanvasStateProps) => {
  const { onAddElement } = props
  const t = useTranslations('datastructureEditor.emptyCanvas')
  const { isReadOnly } = useReadOnly()
  const { onImportFileClick } = useCanvasActions()

  const addElementButton = (elementType: ElementType, label: string) => (
    <Button type="button" variant="outline" disabled={isReadOnly} onClick={() => onAddElement(elementType)}>
      <AddElementIcon elementType={elementType} />
      {label}
    </Button>
  )

  return (
    <div className="pointer-events-auto flex w-full max-w-md flex-col items-center gap-2 px-4 text-center">
      <h3 className="text-lg font-semibold text-gray-700">{t('title')}</h3>
      <p className="mb-2 text-sm text-muted-foreground">{t('description')}</p>
      <Button type="button" variant="outline" disabled={isReadOnly} onClick={onImportFileClick} className="w-full">
        {t('importFile')}
      </Button>
      <div className="grid w-full grid-cols-2 gap-2">
        {addElementButton('class', t('addClass'))}
        {addElementButton('enumeration', t('addEnumeration'))}
      </div>
    </div>
  )
}
