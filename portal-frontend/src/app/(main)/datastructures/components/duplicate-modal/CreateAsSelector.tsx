'use client'

import { useTranslations } from 'next-intl'

import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { cn } from '@/lib/utils'

export const CREATE_AS = {
  NEW_VERSION: 'NEW_VERSION',
  NEW_DATASTRUCTURE: 'NEW_DATASTRUCTURE',
} as const

export type CreateAs = (typeof CREATE_AS)[keyof typeof CREATE_AS]

const isCreateAs = (value: string): value is CreateAs => Object.values<string>(CREATE_AS).includes(value)

export interface CreateAsOption {
  value: CreateAs
  name: string
  description: string
  isDisabled: boolean
}

interface CreateAsSelectorProps {
  value: CreateAs
  options: CreateAsOption[]
  onChange: (value: CreateAs) => void
  isDisabled: boolean
}

export const CreateAsSelector = (props: CreateAsSelectorProps) => {
  const { value, options, onChange, isDisabled } = props
  const t = useTranslations('datastructureEditor.duplicate')

  const handleValueChange = (newValue: string) => {
    if (isCreateAs(newValue)) onChange(newValue)
  }

  return (
    <div className="flex flex-col gap-3">
      <span className="text-sm font-medium">{t('createAs')}</span>
      <RadioGroup
        aria-label={t('createAs')}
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
              option.isDisabled && 'cursor-not-allowed opacity-50',
            )}
          >
            <RadioGroupItem value={option.value} disabled={option.isDisabled} className="mt-1" />
            <span className="flex flex-col gap-1">
              <span className="font-medium">{option.name}</span>
              <span className="text-sm text-gray-600">{option.description}</span>
            </span>
          </label>
        ))}
      </RadioGroup>
    </div>
  )
}
