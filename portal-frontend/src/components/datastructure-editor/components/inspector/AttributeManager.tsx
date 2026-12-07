'use client'

import { PointerActivationConstraints } from '@dnd-kit/dom'
import { move } from '@dnd-kit/helpers'
import { DragDropProvider, type DragEndEvent, PointerSensor } from '@dnd-kit/react'
import { Plus, X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { type ReactNode, useCallback } from 'react'

import { BasicSelect } from '@/components/select/basicSelect/BasicSelect'
import { GroupedSelect } from '@/components/select/grouped-select/GroupedSelect'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { SelectOption } from '@/types/common'

import {
  allowsGeometry,
  anyOfTypesOf,
  ATTRIBUTE_TYPE_GROUPED_OPTIONS,
  cardinalityForDisplay,
  cardinalityForStorage,
  DEFAULT_MULTIPLE_TYPES,
  isGeometryType,
  MULTIPLE_TYPES,
  multipleTypesFields,
  PROPERTY_CARDINALITY_VALUES,
  STRING_FORMATS,
  type StringFormat,
  typedColumnNamesOf,
} from '../../constants/attributeTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import {
  type AttributeNameError,
  getAttributeNameError,
  getNextAttributeName,
  getOtherMemberNames,
  getOtherTypedColumnNames,
} from '../../services/elementNameService'
import { canMultiplicityBePrimaryKey, withoutKeptAnyOf } from '../../services/jsonSchemaExportService'
import { type Attribute, type DatastructureElement, type ValueType } from '../../types/elements'
import { AllowedTypesPicker } from './AllowedTypesPicker'
import { SortableAttributeBody } from './SortableAttributeBody'

const ATTRIBUTE_COLUMN_COUNT = 6
// A click on the handle does not start a drag.
const DRAG_ACTIVATION_DISTANCE_PX = 8
// The value of the format dropdown for "no format"; the select needs a non-empty value.
const NO_FORMAT = 'none'

interface AttributeManagerProps {
  nodeId: string
  element: DatastructureElement
  /** Off until the static modifier is supported end to end. */
  isStaticVisible?: boolean
  /** Off until attribute default values are supported end to end. */
  isDefaultValueVisible?: boolean
}

export const AttributeManager: React.FC<AttributeManagerProps> = props => {
  const { nodeId, element, isStaticVisible = false, isDefaultValueVisible = false } = props
  const { isReadOnly } = useReadOnly()
  const t = useTranslations('datastructureEditor.inspector.attributes')
  const tValidation = useTranslations('datastructureEditor.nameValidation')
  const tFormat = useTranslations('datastructureEditor.attributeFormat')
  const tTypes = useTranslations('datastructureEditor.attributeTypes')

  const { updateNode } = useActiveDiagram()

  const addAttribute = useCallback(() => {
    if ('attributes' in element) {
      const takenNames = element.attributes.map(attribute => attribute.name)
      const newAttribute: Attribute = {
        id: crypto.randomUUID(),
        name: getNextAttributeName(takenNames),
        type: 'String',
        isId: false,
      }
      updateNode(nodeId, {
        attributes: [...element.attributes, newAttribute],
      })
    }
  }, [element, nodeId, updateNode])

  const updateAttribute = useCallback(
    (attributeId: string, updates: Partial<Attribute>) => {
      if ('attributes' in element) {
        const updatedAttributes = element.attributes.map(attr =>
          attr.id === attributeId ? { ...attr, ...updates } : attr,
        )
        updateNode(nodeId, { attributes: updatedAttributes })
      }
    },
    [element, nodeId, updateNode],
  )

  const removeAttribute = useCallback(
    (attributeId: string) => {
      if ('attributes' in element) {
        const updatedAttributes = element.attributes.filter(attr => attr.id !== attributeId)
        updateNode(nodeId, { attributes: updatedAttributes })
      }
    },
    [element, nodeId, updateNode],
  )

  if (!('attributes' in element)) {
    return null
  }

  // Options for the cardinality dropdown of a single attribute. Imported or
  // edge-authored models may carry a multiplicity outside the dropdown's four
  // values (e.g. `*` or a range like `1..5`); we surface that value as an extra
  // option so it stays visible and isn't silently discarded on the next edit.
  const getMultiplicityOptions = (multiplicity?: string): SelectOption<string>[] => {
    const displayed = cardinalityForDisplay(multiplicity)
    const options: SelectOption<string>[] = PROPERTY_CARDINALITY_VALUES.map(value => ({ value, label: value }))
    if (!options.some(option => option.value === displayed)) {
      options.push({ value: displayed, label: displayed })
    }
    return options
  }

  const crsOptions = [
    {
      label: 'EPSG:4326  – WGS84 (Standard)',
      value: 'EPSG:4326',
    },
    {
      label: 'EPSG:3857  – Web Mercator',
      value: 'EPSG:3857',
    },
    {
      label: 'EPSG:25832 – UTM Zone 32N',
      value: 'EPSG:25832',
    },
    {
      label: 'EPSG:25833 – UTM Zone 33N',
      value: 'EPSG:25833',
    },
    {
      label: 'EPSG:4258  – ETRS89',
      value: 'EPSG:4258',
    },
  ]

  const allGeomAttributes = element.attributes.filter(allowsGeometry)

  const firstGeomAttr = allGeomAttributes[0]

  const isFirstGeomAttr = (attributeId: string) => firstGeomAttr?.id === attributeId

  // An attribute whose value can be a geometry has a CRS, the one of the first geometry attribute.
  // A kept anyOf (one the import could not read as types) describes the old type, so a type change
  // drops it.
  const getMetaForTypeChange = (attribute: Attribute, canBeGeometry: boolean): Attribute['meta'] => {
    const meta = withoutKeptAnyOf(attribute.meta)
    if (!canBeGeometry) {
      if (!meta?.gisInfo) return meta
      const { gisInfo: _, ...metaWithoutGisinfo } = meta
      return metaWithoutGisinfo
    }
    const crs = firstGeomAttr?.meta?.gisInfo?.crs ?? crsOptions[0].value
    return { ...meta, gisInfo: { ...meta?.gisInfo, crs } }
  }

  // "Multiple types" keeps the checked types; a single type drops them. Only a String value carries
  // a format the editor sets, so another type clears it.
  const handleTypeChange = (e: string, attribute: Attribute) => {
    if (e === MULTIPLE_TYPES) {
      if (anyOfTypesOf(attribute)) return
      updateAttribute(attribute.id, {
        ...multipleTypesFields(DEFAULT_MULTIPLE_TYPES),
        meta: getMetaForTypeChange(attribute, DEFAULT_MULTIPLE_TYPES.some(isGeometryType)),
        format: undefined,
      })
      return
    }
    updateAttribute(attribute.id, {
      type: e as ValueType,
      additionalTypes: undefined,
      meta: getMetaForTypeChange(attribute, isGeometryType(e as ValueType)),
      ...(e === 'String' ? {} : { format: undefined }),
    })
  }

  // Options for the format dropdown of a String attribute. A stored format outside the list (e.g.
  // `email` from an imported model) stays visible as an extra option, like an unusual cardinality.
  const getFormatOptions = (format?: string): SelectOption<string>[] => {
    const options: SelectOption<string>[] = [
      { value: NO_FORMAT, label: tFormat('none') },
      ...STRING_FORMATS.map(value => ({ value, label: tFormat(value) })),
    ]
    if (format && !STRING_FORMATS.includes(format as StringFormat)) {
      options.push({ value: format, label: format })
    }
    return options
  }

  const handleFormatChange = (e: string, attributeId: string) =>
    updateAttribute(attributeId, { format: e === NO_FORMAT ? undefined : e })
  // The primitive group ends with "Multiple types"; the shared list stays without it.
  const typeOptions = ATTRIBUTE_TYPE_GROUPED_OPTIONS.map((group, index) =>
    index === 0
      ? { ...group, options: [...group.options, { label: tTypes('multipleTypes'), value: MULTIPLE_TYPES }] }
      : group,
  )

  const handleCrsChange = (e: string, attributeId: string) => {
    if (!isFirstGeomAttr(attributeId)) return
    const updatedAttributes = element.attributes.map(attr =>
      allowsGeometry(attr) ? { ...attr, meta: { ...attr.meta, gisInfo: { ...attr.meta?.gisInfo, crs: e } } } : attr,
    )
    updateNode(nodeId, { attributes: updatedAttributes })
  }

  const nameErrorById = new Map(
    element.attributes.map(attribute => [
      attribute.id,
      getAttributeNameError(
        attribute.name,
        getOtherMemberNames(element.attributes, attribute.id),
        getOtherTypedColumnNames(element.attributes, attribute.id),
        typedColumnNamesOf(attribute),
      ),
    ]),
  )
  // Each kind of name error is explained once below the table.
  const nameErrors = [...new Set(nameErrorById.values())].filter(
    (error): error is AttributeNameError => error !== undefined,
  )

  const reorder = (event: DragEndEvent) => {
    const reordered = reorderAttributes(element.attributes, event)
    if (reordered) updateNode(nodeId, { attributes: reordered })
  }

  return (
    <section className="flex flex-col gap-3">
      <h5 className="text-sm font-semibold">{t('title', { count: element.attributes.length })}</h5>

      <AttributeDragDrop isReadOnly={isReadOnly} onDragEnd={reorder}>
        <Table className="table-fixed text-xs">
          <TableHeader>
            <TableRow>
              <TableHead className="h-8 w-4 px-0">
                <span className="sr-only">{t('move')}</span>
              </TableHead>
              <TableHead className="h-8 px-1">{t('name')}</TableHead>
              <TableHead className="h-8 w-[5.5rem] px-1">{t('type')}</TableHead>
              <TableHead className="h-8 w-16 px-1">{t('multiplicity')}</TableHead>
              <TableHead className="h-8 w-7 px-1 text-center">{t('primaryKeyShort')}</TableHead>
              <TableHead className="h-8 w-7 px-1">
                <span className="sr-only">{t('delete')}</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          {element.attributes.map((attribute, index) => {
            const number = index + 1
            const hasNameError = nameErrorById.get(attribute.id) !== undefined
            const allowedTypes = anyOfTypesOf(attribute)
            const canBePrimaryKey = canMultiplicityBePrimaryKey(attribute.multiplicity)
            const rows = (handle?: ReactNode) => (
              <>
                <TableRow className="border-0 hover:bg-transparent">
                  <TableCell className="px-0 py-1">{handle}</TableCell>
                  <TableCell className="px-1 py-1">
                    <Input
                      value={attribute.name}
                      onChange={event => updateAttribute(attribute.id, { name: event.target.value })}
                      className="h-8 px-2 text-xs md:text-xs"
                      disabled={isReadOnly}
                      aria-label={t('nameOf', { number })}
                      aria-invalid={hasNameError}
                    />
                  </TableCell>
                  <TableCell className="px-1 py-1">
                    <GroupedSelect
                      groupedOptions={typeOptions}
                      onValueChange={value => handleTypeChange(value, attribute)}
                      disabled={isReadOnly}
                      value={
                        allowedTypes
                          ? MULTIPLE_TYPES
                          : typeof attribute.type === 'string'
                            ? attribute.type
                            : attribute.type.name
                      }
                      size="sm"
                      triggerClassName="w-full px-2 text-xs"
                    />
                  </TableCell>
                  <TableCell className="px-1 py-1">
                    <BasicSelect
                      options={getMultiplicityOptions(attribute.multiplicity)}
                      onValueChange={value => {
                        const multiplicity = cardinalityForStorage(value)
                        updateAttribute(attribute.id, {
                          multiplicity,
                          ...(canMultiplicityBePrimaryKey(multiplicity) ? {} : { isId: false }),
                        })
                      }}
                      value={cardinalityForDisplay(attribute.multiplicity)}
                      triggerClassName="w-full px-2 text-xs"
                      size="sm"
                      disabled={isReadOnly}
                    />
                  </TableCell>
                  <TableCell className="px-1 py-1 text-center">
                    <Checkbox
                      checked={attribute.isId === true}
                      onCheckedChange={isChecked => updateAttribute(attribute.id, { isId: isChecked === true })}
                      disabled={isReadOnly || !canBePrimaryKey}
                      aria-label={t('primaryKeyOf', { number })}
                      className="size-3.5 align-middle"
                    />
                  </TableCell>
                  <TableCell className="px-1 py-1 text-center">
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon-xs"
                      onClick={() => removeAttribute(attribute.id)}
                      disabled={isReadOnly}
                      aria-label={t('delete')}
                    >
                      <X className="size-3 text-muted-foreground" />
                    </Button>
                  </TableCell>
                </TableRow>

                {allowedTypes && (
                  <TableRow className="border-0 hover:bg-transparent">
                    <TableCell colSpan={ATTRIBUTE_COLUMN_COUNT} className="px-1 pt-0 pb-1">
                      <AllowedTypesPicker
                        attributeId={attribute.id}
                        types={allowedTypes}
                        onChange={types =>
                          updateAttribute(attribute.id, {
                            ...multipleTypesFields(types),
                            meta: getMetaForTypeChange(attribute, types.some(isGeometryType)),
                          })
                        }
                        isDisabled={isReadOnly}
                      />
                    </TableCell>
                  </TableRow>
                )}

                {allowsGeometry(attribute) && (
                  <TableRow className="border-0 hover:bg-transparent">
                    <TableCell colSpan={ATTRIBUTE_COLUMN_COUNT} className="px-1 pt-0 pb-1">
                      <div className="flex items-center gap-2" aria-label={t('crs')}>
                        <span className="text-muted-foreground">{t('crs')}</span>
                        <BasicSelect
                          options={crsOptions}
                          onValueChange={value => handleCrsChange(value, attribute.id)}
                          value={attribute.meta?.gisInfo?.crs}
                          disabled={isReadOnly || !isFirstGeomAttr(attribute.id)}
                          size="sm"
                          triggerClassName="w-full px-2 text-xs"
                        />
                      </div>
                    </TableCell>
                  </TableRow>
                )}

                {attribute.type === 'String' && !anyOfTypesOf(attribute) && (
                  <TableRow className="border-0 hover:bg-transparent">
                    <TableCell colSpan={ATTRIBUTE_COLUMN_COUNT} className="px-1 pt-0 pb-1">
                      <div className="flex items-center gap-2">
                        <label htmlFor={`format-${attribute.id}`} className="text-muted-foreground">
                          {tFormat('label')}
                        </label>
                        <BasicSelect
                          id={`format-${attribute.id}`}
                          options={getFormatOptions(attribute.format)}
                          onValueChange={value => handleFormatChange(value, attribute.id)}
                          value={attribute.format ?? NO_FORMAT}
                          disabled={isReadOnly}
                          size="sm"
                          triggerClassName="w-full px-2 text-xs"
                        />
                      </div>
                    </TableCell>
                  </TableRow>
                )}

                {(isDefaultValueVisible || isStaticVisible) && (
                  <TableRow className="border-0 hover:bg-transparent">
                    <TableCell colSpan={ATTRIBUTE_COLUMN_COUNT} className="space-y-1 px-1 pt-0 pb-1">
                      {isDefaultValueVisible && (
                        <Input
                          value={attribute.defaultValue || ''}
                          onChange={event =>
                            updateAttribute(attribute.id, { defaultValue: event.target.value || undefined })
                          }
                          className="h-8 px-2 text-xs md:text-xs"
                          placeholder={t('defaultValue')}
                          aria-label={t('defaultValue')}
                          disabled={isReadOnly}
                        />
                      )}
                      {isStaticVisible && (
                        <label className="flex items-center gap-2 text-muted-foreground">
                          <input
                            type="checkbox"
                            checked={attribute.isStatic || false}
                            onChange={event => updateAttribute(attribute.id, { isStatic: event.target.checked })}
                            disabled={isReadOnly}
                          />
                          {t('static')}
                        </label>
                      )}
                    </TableCell>
                  </TableRow>
                )}
              </>
            )
            // One body per attribute: an attribute moves with its CRS or format row.
            return isReadOnly ? (
              <TableBody key={attribute.id}>{rows()}</TableBody>
            ) : (
              <SortableAttributeBody
                key={attribute.id}
                id={attribute.id}
                index={index}
                handleLabel={t('moveOf', { number })}
              >
                {rows}
              </SortableAttributeBody>
            )
          })}
        </Table>
      </AttributeDragDrop>

      <div className="text-xs text-muted-foreground">
        <p>{t('legendMultiplicity')}</p>
        <p>{t('legendPrimaryKey')}</p>
      </div>

      {nameErrors.map(error => (
        <p key={error} className="text-xs text-destructive">
          {tValidation(error)}
        </p>
      ))}

      <Button type="button" variant="outline" className="w-full" onClick={addAttribute} disabled={isReadOnly}>
        <Plus className="size-4" />
        {t('add')}
      </Button>
    </section>
  )
}

// The attributes in their new order, or undefined if the drag changed nothing.
export const reorderAttributes = (attributes: Attribute[], event: DragEndEvent): Attribute[] | undefined => {
  const reordered = move(attributes, event)
  return reordered === attributes ? undefined : reordered
}

interface AttributeDragDropProps {
  isReadOnly: boolean
  onDragEnd: (event: DragEndEvent) => void
  children: ReactNode
}

// Without a provider in read-only mode, no row can be dragged.
const AttributeDragDrop = (props: AttributeDragDropProps) => {
  const { isReadOnly, onDragEnd, children } = props
  if (isReadOnly) return children
  return (
    <DragDropProvider
      onDragEnd={onDragEnd}
      sensors={defaults => [
        ...defaults.filter(sensor => sensor !== PointerSensor),
        PointerSensor.configure({
          activationConstraints: [new PointerActivationConstraints.Distance({ value: DRAG_ACTIVATION_DISTANCE_PX })],
        }),
      ]}
    >
      {children}
    </DragDropProvider>
  )
}
