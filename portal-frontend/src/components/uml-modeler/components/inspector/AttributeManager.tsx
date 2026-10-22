'use client'

import { Plus, Trash2 } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useCallback } from 'react'

import { BasicSelect } from '@/components/select/basicSelect/BasicSelect'
import { GroupedSelect } from '@/components/select/grouped-select/GroupedSelect'
import { cn } from '@/lib/utils'
import { SelectOption } from '@/types/common'

import {
  cardinalityForDisplay,
  cardinalityForStorage,
  PROPERTY_CARDINALITY_VALUES,
  UML_GEOMETRY_TYPES,
  UML_STRING_FORMATS,
  UML_TYPE_GROUPED_OPTIONS,
  type UMLStringFormat,
} from '../../constants/umlTypes'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import { getAttributeNameError, getNextAttributeName, getOtherMemberNames } from '../../services/elementNameService'
import { canMultiplicityBePrimaryKey } from '../../services/jsonSchemaExportService'
import { type UMLAttribute, type UMLElement, type UMLGeometryType, type UMLPrimitiveType } from '../../types/uml'

// The value of the format dropdown for "no format"; the select needs a non-empty value.
const NO_FORMAT = 'none'

interface AttributeManagerProps {
  nodeId: string
  element: UMLElement
  /** Off until the static modifier is supported end to end. */
  isStaticVisible?: boolean
  /** Off until attribute default values are supported end to end. */
  isDefaultValueVisible?: boolean
}

export const AttributeManager: React.FC<AttributeManagerProps> = props => {
  const { nodeId, element, isStaticVisible = false, isDefaultValueVisible = false } = props
  const { isReadOnly } = useReadOnly()
  const t = useTranslations('umlModeler.nameValidation')
  const tFormat = useTranslations('umlModeler.attributeFormat')

  const { updateNode } = useActiveDiagram()

  const addAttribute = useCallback(() => {
    if ('attributes' in element) {
      const takenNames = element.attributes.map(attribute => attribute.name)
      const newAttribute: UMLAttribute = {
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
    (attributeId: string, updates: Partial<UMLAttribute>) => {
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

  const isGeometryType = (type: string) => UML_GEOMETRY_TYPES.includes(type as UMLGeometryType)

  const allGeomAttributes = element.attributes.filter(attr => isGeometryType(attr.type as string))

  const firstGeomAttr = allGeomAttributes[0]

  const isFirstGeomAttr = (attributeId: string) => firstGeomAttr?.id === attributeId

  const getMetaForTypeChange = (attribute: UMLAttribute, newType: string): UMLAttribute['meta'] => {
    if (!isGeometryType(newType)) {
      if (!attribute.meta?.gisInfo) return attribute.meta
      const { gisInfo: _, ...metaWithoutGisinfo } = attribute.meta
      return metaWithoutGisinfo
    }
    const crs = firstGeomAttr?.meta?.gisInfo?.crs ?? crsOptions[0].value
    return { ...attribute.meta, gisInfo: { ...attribute.meta?.gisInfo, crs } }
  }

  // Only a String value carries a format the editor sets, so another type clears it.
  const handleTypeChange = (e: string, attribute: UMLAttribute) =>
    updateAttribute(attribute.id, {
      type: e as UMLPrimitiveType | UMLGeometryType,
      meta: getMetaForTypeChange(attribute, e),
      ...(e === 'String' ? {} : { format: undefined }),
    })

  // Options for the format dropdown of a String attribute. A stored format outside the list (e.g.
  // `email` from an imported model) stays visible as an extra option, like an unusual cardinality.
  const getFormatOptions = (format?: string): SelectOption<string>[] => {
    const options: SelectOption<string>[] = [
      { value: NO_FORMAT, label: tFormat('none') },
      ...UML_STRING_FORMATS.map(value => ({ value, label: tFormat(value) })),
    ]
    if (format && !UML_STRING_FORMATS.includes(format as UMLStringFormat)) {
      options.push({ value: format, label: format })
    }
    return options
  }

  const handleFormatChange = (e: string, attributeId: string) =>
    updateAttribute(attributeId, { format: e === NO_FORMAT ? undefined : e })

  const handleCrsChange = (e: string, attributeId: string) => {
    if (!isFirstGeomAttr(attributeId)) return
    const updatedAttributes = element.attributes.map(attr =>
      isGeometryType(attr.type as string)
        ? { ...attr, meta: { ...attr.meta, gisInfo: { ...attr.meta?.gisInfo, crs: e } } }
        : attr,
    )
    updateNode(nodeId, { attributes: updatedAttributes })
  }

  const duplicateAttributeIds = new Set(
    element.attributes
      .filter(attribute => getAttributeNameError(attribute.name, getOtherMemberNames(element.attributes, attribute.id)))
      .map(attribute => attribute.id),
  )

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between">
        <h5 className="text-sm font-medium text-gray-700">Attributes</h5>
        {!isReadOnly && (
          <button
            onClick={addAttribute}
            className="inline-flex items-center gap-1 px-2 py-1 text-xs bg-blue-600 text-white rounded hover:bg-blue-700"
          >
            <Plus size={12} />
            Add Attribute
          </button>
        )}
      </div>

      <div className="space-y-3">
        {element.attributes.map((attribute, index) => (
          <div key={attribute.id} className="p-3 border border-gray-200 rounded-lg space-y-2">
            {!isReadOnly && (
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-gray-500">Attribute {index + 1}</span>
                <button
                  onClick={() => removeAttribute(attribute.id)}
                  className="text-red-500 hover:text-red-700"
                  title="Remove attribute"
                >
                  <Trash2 size={12} />
                </button>
              </div>
            )}

            {/* Name */}
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Name</label>
              <input
                type="text"
                value={attribute.name}
                onChange={e => updateAttribute(attribute.id, { name: e.target.value })}
                className={cn(
                  'w-full px-2 py-1 text-sm border rounded focus:outline-none focus:ring-1 focus:ring-blue-500',
                  duplicateAttributeIds.has(attribute.id) ? 'border-destructive' : 'border-gray-300',
                )}
                placeholder="attributeName"
                disabled={isReadOnly}
                aria-invalid={duplicateAttributeIds.has(attribute.id)}
              />
              {duplicateAttributeIds.has(attribute.id) && (
                <p className="mt-1 text-xs text-destructive">{t('duplicateAttribute')}</p>
              )}
            </div>

            {/* Type */}
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Type</label>
              <GroupedSelect
                groupedOptions={UML_TYPE_GROUPED_OPTIONS}
                onValueChange={e => handleTypeChange(e, attribute)}
                disabled={isReadOnly}
                value={typeof attribute.type === 'string' ? attribute.type : attribute.type.name}
                size="sm"
                triggerClassName="w-full px-2 py-1 text-sm border border-gray-300 rounded focus:outline-none focus:ring-1 focus:ring-blue-500"
              />
            </div>

            {/* Format of a String value */}
            {attribute.type === 'String' && (
              <div>
                <label htmlFor={`format-${attribute.id}`} className="block text-xs font-medium text-gray-600 mb-1">
                  {tFormat('label')}
                </label>
                <BasicSelect
                  id={`format-${attribute.id}`}
                  options={getFormatOptions(attribute.format)}
                  onValueChange={e => handleFormatChange(e, attribute.id)}
                  value={attribute.format ?? NO_FORMAT}
                  triggerClassName="w-full px-2 py-1 text-sm border border-gray-300 rounded focus:outline-none focus:ring-1 focus:ring-blue-500"
                  size="sm"
                  disabled={isReadOnly}
                />
              </div>
            )}

            {/* Cardinality / multiplicity */}
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Cardinality</label>
              <BasicSelect
                options={getMultiplicityOptions(attribute.multiplicity)}
                onValueChange={e => {
                  const multiplicity = cardinalityForStorage(e)
                  updateAttribute(attribute.id, {
                    multiplicity,
                    ...(canMultiplicityBePrimaryKey(multiplicity) ? {} : { isId: false }),
                  })
                }}
                value={cardinalityForDisplay(attribute.multiplicity)}
                triggerClassName="w-full px-2 py-1 text-sm border border-gray-300 rounded focus:outline-none focus:ring-1 focus:ring-blue-500"
                size="sm"
                disabled={isReadOnly}
              />
            </div>

            {/* meta info - CRS */}
            <div className={cn(!isGeometryType(attribute.type as string) && 'hidden')}>
              <label className="block text-xs font-medium text-gray-600 mb-1">CRS</label>
              <BasicSelect
                options={crsOptions}
                onValueChange={e => handleCrsChange(e, attribute.id)}
                value={attribute.meta?.gisInfo?.crs}
                disabled={isReadOnly || !isFirstGeomAttr(attribute.id)}
                size="sm"
                triggerClassName="w-full px-2 py-1 text-sm border border-gray-300 rounded focus:outline-none focus:ring-1 focus:ring-blue-500"
              />
            </div>

            {/* Default Value */}
            {isDefaultValueVisible && (
              <div>
                <label className="block text-xs font-medium text-gray-600 mb-1">Default Value</label>
                <input
                  type="text"
                  value={attribute.defaultValue || ''}
                  onChange={e => updateAttribute(attribute.id, { defaultValue: e.target.value || undefined })}
                  className="w-full px-2 py-1 text-sm border border-gray-300 rounded focus:outline-none focus:ring-1 focus:ring-blue-500"
                  placeholder="Optional default value"
                  disabled={isReadOnly}
                />
              </div>
            )}

            {/* Static checkbox */}
            {isStaticVisible && (
              <div className="flex items-center">
                <input
                  type="checkbox"
                  id={`static-${attribute.id}`}
                  checked={attribute.isStatic || false}
                  onChange={e => updateAttribute(attribute.id, { isStatic: e.target.checked })}
                  className="mr-2"
                  disabled={isReadOnly}
                />
                <label htmlFor={`static-${attribute.id}`} className="text-xs text-gray-600">
                  Static (underlined)
                </label>
              </div>
            )}

            {canMultiplicityBePrimaryKey(attribute.multiplicity) && (
              <div className="flex items-center">
                <input
                  type="checkbox"
                  id={`primary-key-${attribute.id}`}
                  checked={attribute.isId || false}
                  onChange={e => updateAttribute(attribute.id, { isId: e.target.checked })}
                  className="mr-2"
                  disabled={isReadOnly}
                />
                <label htmlFor={`primary-key-${attribute.id}`} className="text-xs text-gray-600">
                  Primary Key {'{id}'}
                </label>
              </div>
            )}
          </div>
        ))}

        {element.attributes.length === 0 && (
          <p className="text-sm text-gray-500 text-center py-4">No attributes defined</p>
        )}
      </div>
    </div>
  )
}
