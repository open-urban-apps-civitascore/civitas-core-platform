'use client'

import { useTranslations } from 'next-intl'
import type { ReactNode } from 'react'

import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { cn } from '@/lib/utils'
import { isVersionIncrement, VERSION_INCREMENTS, type VersionIncrement } from '@/types/datastructures'

interface VersionJumpSelectorProps {
  value: VersionIncrement
  onChange: (value: VersionIncrement) => void
  nextMajorVersion: string
  nextMinorVersion: string
  hint?: ReactNode
  isDisabled?: boolean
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

export const VersionJumpSelector = (props: VersionJumpSelectorProps) => {
  const { value, onChange, nextMajorVersion, nextMinorVersion, hint, isDisabled = false } = props
  const t = useTranslations('datastructureEditor.versionSelection')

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

  const handleValueChange = (newValue: string) => {
    if (isVersionIncrement(newValue)) onChange(newValue)
  }

  return (
    <div className="flex flex-col gap-3">
      <span className="text-sm font-medium">{t('versionJump')}</span>
      <RadioGroup
        aria-label={t('versionJump')}
        value={value}
        onValueChange={handleValueChange}
        disabled={isDisabled}
        className="grid grid-cols-2 gap-3"
      >
        {options.map(option => (
          <label
            key={option.value}
            className={cn(
              'flex cursor-pointer items-start gap-3 rounded-md border p-3',
              option.value === value && 'border-primary bg-primary/5',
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
      {hint && <p className="text-sm text-gray-600">{hint}</p>}
    </div>
  )
}
