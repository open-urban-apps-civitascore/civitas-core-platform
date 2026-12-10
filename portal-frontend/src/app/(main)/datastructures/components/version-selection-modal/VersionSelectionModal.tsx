'use client'

import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { VERSION_INCREMENTS, type VersionIncrement } from '@/types/datastructures'

import { VersionJumpSelector } from '../version-jump/VersionJumpSelector'

interface VersionSelectionModalProps {
  isOpen: boolean
  title: string
  nextMajorVersion: string
  nextMinorVersion: string
  onCancel: () => void
  onConfirm: (versionIncrement: VersionIncrement) => void
}

export const VersionSelectionModal = (props: VersionSelectionModalProps) => {
  const { isOpen, title, nextMajorVersion, nextMinorVersion, onCancel, onConfirm } = props
  const t = useTranslations('datastructureEditor.versionSelection')
  const tActions = useTranslations('common.actions')
  const [versionIncrement, setVersionIncrement] = useState<VersionIncrement>(VERSION_INCREMENTS.MINOR)
  const [isPreviouslyOpen, setIsPreviouslyOpen] = useState(isOpen)

  // Every opening starts with minor.
  if (isOpen !== isPreviouslyOpen) {
    setIsPreviouslyOpen(isOpen)
    if (isOpen) setVersionIncrement(VERSION_INCREMENTS.MINOR)
  }

  return (
    <Dialog open={isOpen} onOpenChange={open => !open && onCancel()}>
      <DialogContent data-testid="versionSelectionModal" aria-describedby={undefined} className="pb-4 sm:max-w-xl">
        <DialogHeader className="-mx-6 border-b px-6 pb-4">
          <DialogTitle>{title}</DialogTitle>
        </DialogHeader>
        <VersionJumpSelector
          value={versionIncrement}
          onChange={setVersionIncrement}
          nextMajorVersion={nextMajorVersion}
          nextMinorVersion={nextMinorVersion}
          hint={t('expectedNumberHint')}
        />
        <DialogFooter className="-mx-6 items-center border-t px-6 pt-4 sm:justify-between">
          <span className="text-sm text-gray-600">{t('draftHint')}</span>
          <div className="flex gap-2">
            <Button data-testid="discardButton" type="button" variant="outline" onClick={onCancel}>
              {tActions('cancel')}
            </Button>
            <Button data-testid="confirmButton" type="button" onClick={() => onConfirm(versionIncrement)}>
              {t('createVersion')}
            </Button>
          </div>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
