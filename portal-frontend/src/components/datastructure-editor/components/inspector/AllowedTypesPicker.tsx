'use client'

import { useTranslations } from 'next-intl'

import { Checkbox } from '@/components/ui/checkbox'

import { JSON_NATIVE_TYPES, MIN_ALLOWED_TYPES, PRIMITIVE_TYPES } from '../../constants/attributeTypes'
import type { PrimitiveType } from '../../types/elements'

interface AllowedTypesPickerProps {
  attributeId: string
  /** The checked types, at least {@link MIN_ALLOWED_TYPES}. */
  types: readonly PrimitiveType[]
  onChange: (types: PrimitiveType[]) => void
  isDisabled?: boolean
}

/**
 * The primitive types a value of an attribute with the type "Multiple types" can have (JSON Schema
 * `anyOf`), for example a measurement that is a number or a text. It offers the JSON native types
 * ({@link JSON_NATIVE_TYPES}). A type of an imported schema that is not one of them (for example
 * Date) shows while it is checked, so the user can uncheck it. A checked type cannot be
 * unchecked when only {@link MIN_ALLOWED_TYPES} are left, so the attribute never falls back to a
 * single type while the user edits it.
 */
export const AllowedTypesPicker = (props: AllowedTypesPickerProps) => {
  const { attributeId, types, onChange, isDisabled = false } = props
  const t = useTranslations('datastructureEditor.attributeTypes')

  const isAtMinimum = types.length <= MIN_ALLOWED_TYPES
  const shownTypes = PRIMITIVE_TYPES.filter(
    candidate => JSON_NATIVE_TYPES.includes(candidate) || types.includes(candidate),
  )

  const toggle = (primitive: PrimitiveType, isChecked: boolean) => {
    const others = types.filter(selected => selected !== primitive)
    const selected = isChecked ? [...others, primitive] : others
    // Keep the order of the type list, so the exported anyOf does not depend on the click order.
    onChange(PRIMITIVE_TYPES.filter(candidate => selected.includes(candidate)))
  }

  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
      <span className="text-muted-foreground" id={`allowed-types-${attributeId}`} title={t('allowedTypesHint')}>
        {t('allowedTypes')}
      </span>
      <div
        className="flex flex-wrap gap-x-3 gap-y-1"
        role="group"
        aria-labelledby={`allowed-types-${attributeId}`}
        aria-describedby={`allowed-types-hint-${attributeId}`}
      >
        {shownTypes.map(primitive => {
          const checkboxId = `allowed-type-${attributeId}-${primitive}`
          const isChecked = types.includes(primitive)
          return (
            <div key={primitive} className="flex items-center gap-1">
              <Checkbox
                id={checkboxId}
                checked={isChecked}
                onCheckedChange={checked => toggle(primitive, checked === true)}
                disabled={isDisabled || (isChecked && isAtMinimum)}
                className="size-3.5"
              />
              <label htmlFor={checkboxId} className="text-muted-foreground">
                {primitive}
              </label>
            </div>
          )
        })}
      </div>
      <span className="sr-only" id={`allowed-types-hint-${attributeId}`}>
        {t('allowedTypesHint')}
      </span>
    </div>
  )
}
