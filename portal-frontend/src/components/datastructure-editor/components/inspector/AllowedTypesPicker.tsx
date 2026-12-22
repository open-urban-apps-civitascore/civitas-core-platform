'use client'

import { useTranslations } from 'next-intl'

import { ComboboxMultiSelect } from '@/components/combobox-multi-select/ComboboxMultiSelect'

import { MIN_ALLOWED_TYPES, VALUE_TYPES } from '../../constants/attributeTypes'
import type { ValueType } from '../../types/elements'

interface AllowedTypesPickerProps {
  attributeId: string
  /** The selected types, at least {@link MIN_ALLOWED_TYPES}. */
  types: readonly ValueType[]
  onChange: (types: ValueType[]) => void
  isDisabled?: boolean
}

const TYPE_OPTIONS = VALUE_TYPES.map(type => ({ label: type, value: type }))

/**
 * The types a value of an attribute with the type "Multiple data types" can have (JSON Schema
 * `anyOf`), for example a measurement that is a number or a text: every primitive and geometry
 * type. A change that leaves fewer than {@link MIN_ALLOWED_TYPES} types is ignored, so the attribute
 * never falls back to a single type while the user edits it.
 */
export const AllowedTypesPicker = (props: AllowedTypesPickerProps) => {
  const { attributeId, types, onChange, isDisabled = false } = props
  const t = useTranslations('datastructureEditor.attributeTypes')
  const inputId = `allowed-types-${attributeId}`
  const hintId = `${inputId}-hint`

  const change = (values: string[]) => {
    if (values.length < MIN_ALLOWED_TYPES) return
    // Keep the order of the type list, so the exported anyOf does not depend on the click order.
    onChange(VALUE_TYPES.filter(type => values.includes(type)))
  }

  return (
    <div className="flex flex-col gap-1" data-testid={`allowed-types-${attributeId}`}>
      <label htmlFor={inputId} className="text-muted-foreground">
        {t('allowedTypes')}
      </label>
      <ComboboxMultiSelect
        id={inputId}
        items={TYPE_OPTIONS}
        value={[...types]}
        onValueChange={change}
        disabled={isDisabled}
        className="min-h-8 text-xs"
        ariaDescribedBy={hintId}
        minSelected={MIN_ALLOWED_TYPES}
      />
      <p id={hintId} className="text-muted-foreground text-xs">
        {t('allowedTypesHint')}
      </p>
    </div>
  )
}
