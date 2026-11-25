'use client'

import { Lock } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ChangeEvent, useCallback } from 'react'

import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Switch } from '@/components/ui/switch'
import { Textarea } from '@/components/ui/textarea'

import { STEREOTYPES } from '../../constants/attributeTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import { getElementNameError, getOtherElementNames } from '../../services/elementNameService'
import type { DatastructureNode } from '../../types/diagram'
import { hasAttributes } from '../../types/elements'
import type { ReadOnlyReason } from '../../types/session'
import { AttributeManager } from './AttributeManager'
import { EnumerationValues } from './EnumerationValues'
import { OutgoingRelationships } from './OutgoingRelationships'

interface NodePropertyEditorProps {
  node: DatastructureNode
  readOnlyReason?: ReadOnlyReason
  /** Off until the stereotype field is supported end to end. */
  isStereotypeVisible?: boolean
  /** Off until the static modifier is supported end to end. */
  isStaticVisible?: boolean
  /** Off until attribute default values are supported end to end. */
  isDefaultValueVisible?: boolean
}

export const NodePropertyEditor: React.FC<NodePropertyEditorProps> = ({
  node,
  readOnlyReason,
  isStereotypeVisible = false,
  isStaticVisible = false,
  isDefaultValueVisible = false,
}) => {
  const { diagram, updateNode, setRootNode } = useActiveDiagram()
  const { isReadOnly } = useReadOnly()
  const t = useTranslations('datastructureEditor.inspector')
  const tValidation = useTranslations('datastructureEditor.nameValidation')

  const element = node.data.element
  const nameError = getElementNameError(element.name, getOtherElementNames(diagram.nodes, node.id))
  const nameId = `element-name-${node.id}`
  const descriptionId = `element-description-${node.id}`
  const rootId = `element-root-${node.id}`
  const stereotypeId = `element-stereotype-${node.id}`

  const handleNameChange = useCallback(
    (event: ChangeEvent<HTMLInputElement>) => updateNode(node.id, { name: event.target.value }),
    [node.id, updateNode],
  )

  const handleDescriptionChange = useCallback(
    (event: ChangeEvent<HTMLTextAreaElement>) =>
      updateNode(node.id, { documentation: event.target.value || undefined }),
    [node.id, updateNode],
  )

  const handleStereotypeChange = useCallback(
    (event: ChangeEvent<HTMLSelectElement>) => updateNode(node.id, { stereotype: event.target.value || undefined }),
    [node.id, updateNode],
  )

  const availableStereotypes = STEREOTYPES[element.type] || []

  return (
    <div className="flex flex-col gap-6">
      <section className="flex flex-col gap-4">
        <h4 className="text-sm font-semibold">
          {t(element.type === 'enumeration' ? 'element.enumeration' : 'element.class')}
        </h4>

        <div className="flex flex-col gap-1.5">
          <Label htmlFor={nameId} className="gap-0">
            {t('element.name')}
            {!isReadOnly && <span className="ml-1 text-red-500">*</span>}
          </Label>
          <Input
            id={nameId}
            value={element.name}
            onChange={handleNameChange}
            disabled={isReadOnly}
            aria-invalid={nameError !== undefined}
          />
          {nameError && <p className="text-xs text-destructive">{tValidation(nameError)}</p>}
        </div>

        <div className="flex flex-col gap-1.5">
          <Label htmlFor={descriptionId}>{t('element.description')}</Label>
          <Textarea
            id={descriptionId}
            value={element.documentation ?? ''}
            onChange={handleDescriptionChange}
            disabled={isReadOnly}
          />
        </div>

        {/* Enumerations are scalar values and can never be the record root. */}
        {element.type !== 'enumeration' && (
          <div className="flex items-start gap-2">
            <Switch
              id={rootId}
              checked={element.isRoot === true}
              onCheckedChange={isChecked => setRootNode(isChecked ? node.id : null)}
              disabled={isReadOnly}
              aria-describedby={`${rootId}-hint`}
            />
            <div className="flex flex-col gap-1">
              <Label htmlFor={rootId}>{t('element.rootClass')}</Label>
              <p id={`${rootId}-hint`} className="text-xs text-muted-foreground">
                {t('element.rootClassHint')}
              </p>
            </div>
          </div>
        )}

        {isStereotypeVisible && availableStereotypes.length > 0 && (
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={stereotypeId}>{t('element.stereotype')}</Label>
            <select
              id={stereotypeId}
              value={element.stereotype || ''}
              onChange={handleStereotypeChange}
              className="w-full rounded-md border border-gray-300 px-3 py-2"
              disabled={isReadOnly}
            >
              <option value="">{t('element.noStereotype')}</option>
              {availableStereotypes.map(stereotype => (
                <option key={stereotype} value={stereotype}>
                  {stereotype}
                </option>
              ))}
            </select>
          </div>
        )}
      </section>

      {hasAttributes(element) && (
        <AttributeManager
          nodeId={node.id}
          element={element}
          isStaticVisible={isStaticVisible}
          isDefaultValueVisible={isDefaultValueVisible}
        />
      )}

      {element.type === 'enumeration' && <EnumerationValues nodeId={node.id} element={element} />}

      {element.type !== 'enumeration' && <OutgoingRelationships nodeId={node.id} />}

      {isReadOnly && (
        <p className="flex items-start gap-2 rounded-md border p-3 text-xs text-muted-foreground">
          <Lock className="mt-0.5 size-3.5 shrink-0" aria-hidden="true" />
          {readOnlyReason === 'standard' ? t('readOnlyNoticeStandard') : t('readOnlyNotice')}
        </p>
      )}
    </div>
  )
}
