import { describe, expect, it } from 'vitest'

import type { DatastructureNode } from '../types/diagram'
import type { Attribute, ClassElement } from '../types/elements'
import {
  getAttributeNameError,
  getElementNameError,
  getEnumValueNameError,
  getInvalidNodeIds,
  getNameSignature,
  getNextAttributeName,
  getNextElementName,
  getOtherTypedColumnNames,
  hasInvalidNamesInDiagram,
} from './elementNameService'

const node = (id: string, name: string, attributeNames: string[] = []): DatastructureNode =>
  ({
    id,
    type: 'class',
    position: { x: 0, y: 0 },
    data: {
      element: {
        id,
        name,
        type: 'class',
        attributes: attributeNames.map((attributeName, index) => ({
          id: `${id}-${index}`,
          name: attributeName,
          type: 'String',
        })),
        operations: [],
      },
      label: name,
    },
  }) as unknown as DatastructureNode

const enumNode = (id: string, name: string, valueNames: string[] = []): DatastructureNode =>
  ({
    id,
    type: 'enumeration',
    position: { x: 0, y: 0 },
    data: {
      element: {
        id,
        name,
        type: 'enumeration',
        literals: valueNames.map((valueName, index) => ({ id: `${id}-${index}`, name: valueName })),
      },
      label: name,
    },
  }) as unknown as DatastructureNode

describe('getElementNameError', () => {
  it.each(['Sensor', 'sensor_value', '_Sensor', 'Sensor2'])('accepts %s', name => {
    expect(getElementNameError(name, [])).toBeUndefined()
  })

  it.each(['2Sensor', 'Foo Bar', 'Foo-Bar', 'Straße', ' Sensor'])('rejects the characters of %s', name => {
    expect(getElementNameError(name, [])).toBe('invalidCharacters')
  })

  it('requires a name', () => {
    expect(getElementNameError('', [])).toBe('required')
  })

  it('rejects a name another class already has', () => {
    expect(getElementNameError('Sensor', ['Sensor'])).toBe('duplicateElement')
  })

  it('accepts a name that differs from another only in case', () => {
    expect(getElementNameError('sensor', ['Sensor'])).toBeUndefined()
  })
})

describe('hasInvalidNamesInDiagram', () => {
  it('is false for unique valid names', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Sensor'), node('b', 'Station')])).toBe(false)
  })

  it('is true for two classes with the same name', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Sensor'), node('b', 'Sensor')])).toBe(true)
  })

  it('is true for one class with invalid characters', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Foo Bar')])).toBe(true)
  })

  it('is true for an enumeration and a class with the same name', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Status'), enumNode('b', 'Status')])).toBe(true)
  })

  it('is true for an enumeration with invalid characters', () => {
    expect(hasInvalidNamesInDiagram([enumNode('a', 'Neue Aufzählung')])).toBe(true)
  })

  it('is true for two attributes of one class with the same name', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Sensor', ['value', 'value'])])).toBe(true)
  })

  it('is false for the same attribute name in two classes', () => {
    expect(hasInvalidNamesInDiagram([node('a', 'Sensor', ['value']), node('b', 'Station', ['value'])])).toBe(false)
  })

  it('is true for two values of one enumeration with the same name', () => {
    expect(hasInvalidNamesInDiagram([enumNode('a', 'Status', ['ACTIVE', 'ACTIVE'])])).toBe(true)
  })

  it('is true for an enumeration with an empty value', () => {
    expect(hasInvalidNamesInDiagram([enumNode('a', 'Status', ['ACTIVE', ' '])])).toBe(true)
  })

  it('is false for the same value name in two enumerations', () => {
    expect(hasInvalidNamesInDiagram([enumNode('a', 'Status', ['ACTIVE']), enumNode('b', 'Mode', ['ACTIVE'])])).toBe(
      false,
    )
  })
})

describe('getInvalidNodeIds', () => {
  it('contains only the nodes with an invalid name', () => {
    const nodes = [node('a', 'Sensor'), node('b', 'Sensor'), node('c', 'Station')]

    expect(getInvalidNodeIds(nodes)).toEqual(new Set(['a', 'b']))
  })
})

describe('getNameSignature', () => {
  it('does not change when only a position changes', () => {
    const moved = { ...node('a', 'Sensor', ['value']), position: { x: 100, y: 50 } }

    expect(getNameSignature([moved])).toBe(getNameSignature([node('a', 'Sensor', ['value'])]))
  })

  it('changes when an attribute name changes', () => {
    expect(getNameSignature([node('a', 'Sensor', ['value'])])).not.toBe(
      getNameSignature([node('a', 'Sensor', ['level'])]),
    )
  })

  it('changes when a change of multiplicity adds or removes typed columns', () => {
    const withReading = (multiplicity: string) => {
      const sensor = node('a', 'Sensor', ['reading', 'reading_number'])
      const element = sensor.data.element as ClassElement
      element.attributes[0] = { ...element.attributes[0], additionalTypes: ['Number'], multiplicity }
      return [sensor]
    }

    // A list has no typed columns, a single value has reading_number, which another attribute has.
    expect(getNameSignature(withReading('*'))).not.toBe(getNameSignature(withReading('1')))
    expect(getInvalidNodeIds(withReading('*'))).toEqual(new Set())
    expect(getInvalidNodeIds(withReading('1'))).toEqual(new Set(['a']))
  })

  it('changes when an enumeration value name changes', () => {
    expect(getNameSignature([enumNode('a', 'Status', ['ACTIVE'])])).not.toBe(
      getNameSignature([enumNode('a', 'Status', ['INACTIVE'])]),
    )
  })
})

describe('getEnumValueNameError', () => {
  it('rejects a name another value already has', () => {
    expect(getEnumValueNameError('ACTIVE', ['ACTIVE'])).toBe('duplicateEnumValue')
  })

  it('accepts a unique name', () => {
    expect(getEnumValueNameError('ACTIVE', ['INACTIVE'])).toBeUndefined()
  })

  it.each(['', '  '])('rejects an empty name (%j)', name => {
    expect(getEnumValueNameError(name, [])).toBe('emptyEnumValue')
  })
})

describe('getAttributeNameError', () => {
  it('rejects a name another attribute already has', () => {
    expect(getAttributeNameError('value', ['value'])).toBe('duplicateAttribute')
  })

  it('accepts a unique name', () => {
    expect(getAttributeNameError('value', ['unit'])).toBeUndefined()
  })

  it('rejects the name of a typed column of another attribute', () => {
    expect(getAttributeNameError('result_number', ['result'], ['result_number'])).toBe('typedColumnName')
  })

  it('accepts a name of 63 bytes and rejects a longer one', () => {
    expect(getAttributeNameError('a'.repeat(63), [])).toBeUndefined()
    expect(getAttributeNameError('a'.repeat(64), [])).toBe('columnNameTooLong')
  })

  it('counts the bytes, not the characters, of a name', () => {
    // "ä" is two bytes in UTF-8.
    expect(getAttributeNameError('ä'.repeat(32), [])).toBe('columnNameTooLong')
  })

  it('rejects a name whose typed column is longer than 63 bytes', () => {
    const name = 'a'.repeat(50)
    expect(getAttributeNameError(name, [], [], [`${name}_number`])).toBeUndefined()
    expect(getAttributeNameError(name, [], [], [`${name}_multilinestring`])).toBe('columnNameTooLong')
  })
})

describe('typed column names', () => {
  const observation = (resultName: string, otherName: string, additionalTypes: Attribute['additionalTypes']) =>
    ({
      id: 'obs',
      type: 'class',
      position: { x: 0, y: 0 },
      data: {
        element: {
          id: 'obs',
          name: 'Observation',
          type: 'class',
          attributes: [
            { id: 'a1', name: resultName, type: 'String', additionalTypes },
            { id: 'a2', name: otherName, type: 'Number' },
          ],
          operations: [],
        },
        label: 'Observation',
      },
    }) as unknown as DatastructureNode

  it('marks a class where an attribute takes the typed column name of another', () => {
    expect(hasInvalidNamesInDiagram([observation('result', 'result_number', ['Number'])])).toBe(true)
    expect(hasInvalidNamesInDiagram([observation('result', 'result_boolean', ['Number', 'Boolean'])])).toBe(true)
  })

  it('accepts the name when the attribute has no typed column of that kind', () => {
    expect(hasInvalidNamesInDiagram([observation('result', 'result_boolean', ['Number'])])).toBe(false)
    expect(hasInvalidNamesInDiagram([observation('result', 'result_number', undefined)])).toBe(false)
  })

  it('names the typed columns of the other attributes only', () => {
    const attributes = [
      { id: 'a1', name: 'result', type: 'String', additionalTypes: ['Integer', 'Boolean'] },
      { id: 'a2', name: 'count', type: 'Integer', additionalTypes: ['Number'] },
    ] as Attribute[]

    expect(getOtherTypedColumnNames(attributes, 'a2')).toEqual(['result_integer', 'result_boolean'])
    expect(getOtherTypedColumnNames(attributes, 'a1')).toEqual(['count_integer', 'count_number'])
  })

  it('changes the name signature when the types change', () => {
    expect(getNameSignature([observation('result', 'value', ['Number'])])).not.toBe(
      getNameSignature([observation('result', 'value', undefined)]),
    )
  })
})

describe('getNextAttributeName', () => {
  it('takes the lowest free number', () => {
    expect(getNextAttributeName(['neuesAttribut'])).toBe('neuesAttribut2')
  })
})

describe('getNextElementName', () => {
  it('keeps the default name when it is free', () => {
    expect(getNextElementName('class', ['Sensor'])).toBe('NeueKlasse')
  })

  it('takes the lowest free number', () => {
    expect(getNextElementName('class', ['NeueKlasse', 'NeueKlasse3'])).toBe('NeueKlasse2')
  })
})
