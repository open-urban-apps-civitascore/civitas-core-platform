'use client'

import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { cn } from '@/lib/utils'
import { isVersionIncrement, VERSION_INCREMENTS, type VersionIncrement } from '@/types/datastructures'

interface VersionSelectionModalProps {
  isOpen: boolean
  title: string
  nextMajorVersion: string
  nextMinorVersion: string
  onCancel: () => void
  onConfirm: (versionIncrement: VersionIncrement) => void
}

interface VersionNumberProps {
  version: string
  increasingPartIndex: number
}

const MAJOR_PART_INDEX = 0
const MINOR_PART_INDEX = 1

const VersionNumber = (props: VersionNumberProps) => {
  const { version, increasingPartIndex } = props
  const parts = version.split('.')
  const leadingParts = parts.slice(0, increasingPartIndex).join('.')
  const trailingParts = parts.slice(increasingPartIndex + 1).join('.')

  return (
    <span className="font-mono text-gray-600">
      {leadingParts && `${leadingParts}.`}
      <span className="font-bold text-foreground">{parts[increasingPartIndex]}</span>
      {trailingParts && `.${trailingParts}`}
    </span>
  )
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

  const options = [
    {
      value: VERSION_INCREMENTS.MAJOR,
      name: t('major'),
      version: nextMajorVersion,
      increasingPartIndex: MAJOR_PART_INDEX,
      description: t('majorDescription'),
    },
    {
      value: VERSION_INCREMENTS.MINOR,
      name: t('minor'),
      version: nextMinorVersion,
      increasingPartIndex: MINOR_PART_INDEX,
      description: t('minorDescription'),
    },
  ]

  const handleValueChange = (value: string) => {
    if (isVersionIncrement(value)) setVersionIncrement(value)
  }

  return (
    <Dialog open={isOpen} onOpenChange={open => !open && onCancel()}>
      <DialogContent data-testid="versionSelectionModal" aria-describedby={undefined} className="pb-4 sm:max-w-xl">
        <DialogHeader className="-mx-6 border-b px-6 pb-4">
          <DialogTitle>{title}</DialogTitle>
        </DialogHeader>
        <div className="flex flex-col gap-3">
          <span className="text-sm font-medium">{t('versionJump')}</span>
          <RadioGroup
            aria-label={t('versionJump')}
            value={versionIncrement}
            onValueChange={handleValueChange}
            className="grid grid-cols-2 gap-3"
          >
            {options.map(option => (
              <label
                key={option.value}
                className={cn(
                  'flex cursor-pointer items-start gap-3 rounded-md border p-3',
                  option.value === versionIncrement && 'border-primary bg-primary/5',
                )}
              >
                <RadioGroupItem value={option.value} className="mt-1" />
                <span className="flex flex-col gap-1">
                  <span className="flex items-baseline gap-2">
                    <span className="font-medium">{option.name}</span>
                    <VersionNumber version={option.version} increasingPartIndex={option.increasingPartIndex} />
                  </span>
                  <span className="text-sm text-gray-600">{option.description}</span>
                </span>
              </label>
            ))}
          </RadioGroup>
          <p className="text-sm text-gray-600">{t('expectedNumberHint')}</p>
        </div>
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
