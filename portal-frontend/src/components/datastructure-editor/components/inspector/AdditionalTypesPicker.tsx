'use client'

import { useTranslations } from 'next-intl'

import { Checkbox } from '@/components/ui/checkbox'

import { PRIMITIVE_TYPES } from '../../constants/attributeTypes'
import type { PrimitiveType } from '../../types/elements'

interface AdditionalTypesPickerProps {
  attributeId: string
  /** The attribute's own type. It is always allowed, so the picker does not offer it. */
  type: PrimitiveType
  additionalTypes: readonly PrimitiveType[]
  onChange: (additionalTypes: PrimitiveType[]) => void
  isDisabled?: boolean
}

/**
 * Lets the modeller allow more primitive types for one attribute value (JSON Schema `anyOf`), for
 * example a measurement that is a number or a text.
 */
export const AdditionalTypesPicker = (props: AdditionalTypesPickerProps) => {
  const { attributeId, type, additionalTypes, onChange, isDisabled = false } = props
  const t = useTranslations('datastructureEditor.attributeTypes')

  const offeredTypes = PRIMITIVE_TYPES.filter(primitive => primitive !== type)

  const toggle = (primitive: PrimitiveType, isChecked: boolean) => {
    const others = additionalTypes.filter(selected => selected !== primitive && selected !== type)
    // Keep the order of the type list, so the exported anyOf does not depend on the click order.
    const selected = isChecked ? [...others, primitive] : others
    onChange(PRIMITIVE_TYPES.filter(candidate => selected.includes(candidate)))
  }

  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
      <span className="text-muted-foreground" id={`additional-types-${attributeId}`} title={t('additionalTypesHint')}>
        {t('additionalTypes')}
      </span>
      <div
        className="flex flex-wrap gap-x-3 gap-y-1"
        role="group"
        aria-labelledby={`additional-types-${attributeId}`}
        aria-describedby={`additional-types-hint-${attributeId}`}
      >
        {offeredTypes.map(primitive => {
          const checkboxId = `additional-type-${attributeId}-${primitive}`
          return (
            <div key={primitive} className="flex items-center gap-1">
              <Checkbox
                id={checkboxId}
                checked={additionalTypes.includes(primitive)}
                onCheckedChange={checked => toggle(primitive, checked === true)}
                disabled={isDisabled}
                className="size-3.5"
              />
              <label htmlFor={checkboxId} className="text-muted-foreground">
                {primitive}
              </label>
            </div>
          )
        })}
      </div>
      <span className="sr-only" id={`additional-types-hint-${attributeId}`}>
        {t('additionalTypesHint')}
      </span>
    </div>
  )
}
