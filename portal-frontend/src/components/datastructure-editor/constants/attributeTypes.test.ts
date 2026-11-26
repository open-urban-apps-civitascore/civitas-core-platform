import { describe, expect, it } from 'vitest'

import {
  anyOfTypesOf,
  cardinalityForDisplay,
  cardinalityForStorage,
  formatAttributeType,
  PROPERTY_CARDINALITY_VALUES,
  typedColumnNamesOf,
} from './attributeTypes'

describe('cardinalityForDisplay', () => {
  it('shows an unset multiplicity as "1"', () => {
    expect(cardinalityForDisplay(undefined)).toBe('1')
    expect(cardinalityForDisplay('')).toBe('1')
  })

  it('passes a set multiplicity through unchanged', () => {
    for (const value of PROPERTY_CARDINALITY_VALUES) {
      expect(cardinalityForDisplay(value)).toBe(value)
    }
  })

  it('passes a non-dropdown multiplicity through unchanged so it stays visible', () => {
    expect(cardinalityForDisplay('*')).toBe('*')
    expect(cardinalityForDisplay('1..5')).toBe('1..5')
  })
})

describe('cardinalityForStorage', () => {
  it('clears the field when "1" is selected (unset already means exactly-one)', () => {
    expect(cardinalityForStorage('1')).toBeUndefined()
  })

  it('persists every other dropdown value verbatim', () => {
    expect(cardinalityForStorage('0..1')).toBe('0..1')
    expect(cardinalityForStorage('0..*')).toBe('0..*')
    expect(cardinalityForStorage('1..*')).toBe('1..*')
  })
})

describe('cardinality round-trip', () => {
  // An unset attribute that the user opens and re-selects as "1" must stay unset,
  // keeping pre-existing models byte-identical.
  it('treats unset and an explicit "1" selection as identical storage', () => {
    expect(cardinalityForStorage(cardinalityForDisplay(undefined))).toBeUndefined()
  })

  it('round-trips every dropdown value through display and back to storage', () => {
    for (const value of PROPERTY_CARDINALITY_VALUES) {
      const stored = cardinalityForStorage(cardinalityForDisplay(value))
      // "1" normalises to undefined; every other value is preserved.
      expect(stored).toBe(value === '1' ? undefined : value)
    }
  })
})

describe('anyOfTypesOf', () => {
  it('lists the own type first, then the additional types without repeats', () => {
    expect(anyOfTypesOf({ type: 'String', additionalTypes: ['Number', 'String', 'Boolean'] })).toEqual([
      'String',
      'Number',
      'Boolean',
    ])
  })

  it('is null for a single type', () => {
    expect(anyOfTypesOf({ type: 'String' })).toBeNull()
    expect(anyOfTypesOf({ type: 'String', additionalTypes: [] })).toBeNull()
    expect(anyOfTypesOf({ type: 'String', additionalTypes: ['String'] })).toBeNull()
  })

  it('takes a geometry as one of the types', () => {
    expect(anyOfTypesOf({ type: 'Point', additionalTypes: ['Number'] })).toEqual(['Point', 'Number'])
  })

  it('ignores additional types on a class reference', () => {
    expect(anyOfTypesOf({ type: { id: 'c1', name: 'Address' }, additionalTypes: ['Number'] })).toBeNull()
  })
})

describe('formatAttributeType', () => {
  it('joins more than one type with a bar', () => {
    expect(formatAttributeType({ type: 'String', additionalTypes: ['Number'] })).toBe('String | Number')
  })

  it('shows a single type and a class reference by name', () => {
    expect(formatAttributeType({ type: 'Integer' })).toBe('Integer')
    expect(formatAttributeType({ type: { id: 'c1', name: 'Address' } })).toBe('Address')
  })
})

describe('typedColumnNamesOf', () => {
  it('names one column for each type except String, in the order of the types', () => {
    expect(typedColumnNamesOf({ name: 'result', type: 'String', additionalTypes: ['Integer', 'Boolean'] })).toEqual([
      'result_integer',
      'result_boolean',
    ])
    expect(
      typedColumnNamesOf({
        name: 'v',
        type: 'Number',
        additionalTypes: ['Integer', 'Date', 'DateTime', 'Uuid', 'Point', 'MultiPolygon'],
      }),
    ).toEqual(['v_number', 'v_integer', 'v_date', 'v_datetime', 'v_uuid', 'v_point', 'v_multipolygon'])
  })

  it('names no column for a single type', () => {
    expect(typedColumnNamesOf({ name: 'name', type: 'String' })).toEqual([])
    expect(typedColumnNamesOf({ name: 'count', type: 'Integer', additionalTypes: ['Integer'] })).toEqual([])
  })

  it('gives no typed columns for a list of values, which PostGIS keeps as one JSONB column', () => {
    expect(
      typedColumnNamesOf({ name: 'readings', type: 'String', additionalTypes: ['Number'], multiplicity: '*' }),
    ).toEqual([])
    expect(
      typedColumnNamesOf({ name: 'readings', type: 'String', additionalTypes: ['Number'], multiplicity: '0..1' }),
    ).toEqual(['readings_number'])
  })
})
