'use client'

import { Plus, Trash2 } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useEffect, useRef, useState } from 'react'

import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import { getEnumValueNameError, getOtherMemberNames, hasDuplicateMemberNames } from '../../services/elementNameService'
import type { EnumerationElement, EnumLiteral } from '../../types/elements'

// A number stays a number if the new name is one; otherwise the export takes the name.
const valueAfterRename = (previous: EnumLiteral['value'], name: string): EnumLiteral['value'] => {
  if (typeof previous !== 'number') return undefined
  const number = Number(name)
  return name.trim() !== '' && Number.isFinite(number) ? number : undefined
}

interface EnumerationValuesProps {
  nodeId: string
  element: EnumerationElement
}

export const EnumerationValues = (props: EnumerationValuesProps) => {
  const { nodeId, element } = props
  const { updateNode } = useActiveDiagram()
  const { isReadOnly } = useReadOnly()
  const t = useTranslations('datastructureEditor.inspector.values')
  const tValidation = useTranslations('datastructureEditor.nameValidation')
  const valueInputs = useRef(new Map<string, HTMLInputElement>())
  const [addedValueId, setAddedValueId] = useState<string>()

  // Focuses the field of a new value.
  useEffect(() => {
    if (addedValueId === undefined) return
    valueInputs.current.get(addedValueId)?.focus()
    setAddedValueId(undefined)
  }, [addedValueId, element.literals])

  const addValue = () => {
    const newValue = { id: crypto.randomUUID(), name: '' }
    updateNode(nodeId, { literals: [...element.literals, newValue] })
    setAddedValueId(newValue.id)
  }

  const renameValue = (valueId: string, name: string) =>
    updateNode(nodeId, {
      literals: element.literals.map(literal =>
        literal.id === valueId ? { ...literal, name, value: valueAfterRename(literal.value, name) } : literal,
      ),
    })

  const removeValue = (valueId: string) =>
    updateNode(nodeId, { literals: element.literals.filter(literal => literal.id !== valueId) })

  return (
    <section className="flex flex-col gap-3">
      <h5 className="text-sm font-semibold">{t('title', { count: element.literals.length })}</h5>

      <ul className="flex flex-col gap-2">
        {element.literals.map((literal, index) => {
          const error = getEnumValueNameError(literal.name, getOtherMemberNames(element.literals, literal.id))
          return (
            <li key={literal.id} className="flex flex-col gap-1">
              <div className="flex items-center gap-2">
                <Input
                  ref={input => {
                    if (input) valueInputs.current.set(literal.id, input)
                    else valueInputs.current.delete(literal.id)
                  }}
                  value={literal.name}
                  onChange={event => renameValue(literal.id, event.target.value)}
                  disabled={isReadOnly}
                  aria-label={t('value', { number: index + 1 })}
                  aria-invalid={error !== undefined}
                />
                <Button
                  type="button"
                  variant="ghost"
                  size="icon"
                  onClick={() => removeValue(literal.id)}
                  disabled={isReadOnly}
                  aria-label={t('delete')}
                >
                  <Trash2 className="size-4 text-muted-foreground" />
                </Button>
              </div>
              {error === 'emptyEnumValue' && <p className="text-xs text-destructive">{tValidation(error)}</p>}
            </li>
          )
        })}
      </ul>

      {hasDuplicateMemberNames(element.literals) && (
        <p className="text-xs text-destructive">{tValidation('duplicateEnumValue')}</p>
      )}

      <Button type="button" variant="outline" className="w-full" onClick={addValue} disabled={isReadOnly}>
        <Plus className="size-4" />
        {t('add')}
      </Button>
    </section>
  )
}
