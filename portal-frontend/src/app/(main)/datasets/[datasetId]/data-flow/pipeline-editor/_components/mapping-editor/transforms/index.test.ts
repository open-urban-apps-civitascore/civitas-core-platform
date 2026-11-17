import { describe, expect, it } from 'vitest'

import { UML_GEOMETRY_TYPES } from '@/components/datastructure-editor/constants/attributeTypes'

import { literalOutputPort, literalTypeOf, mappingRegistry } from './index'

describe('output ports', () => {
  it('label every output port with the subtype it produces', () => {
    for (const def of mappingRegistry.list) {
      for (const port of def.outputs) {
        expect(port.label, `output of ${def.type}`).toBe(port.dataType)
      }
    }
  })
})

describe('literalOutputPort', () => {
  it('labels a primitive port with its engine subtype', () => {
    expect(literalOutputPort('String')).toEqual({ id: 'out', label: 'str', type: 'scalar', dataType: 'str' })
    expect(literalOutputPort('Integer')).toEqual({ id: 'out', label: 'int', type: 'scalar', dataType: 'int' })
    expect(literalOutputPort('Boolean')).toEqual({ id: 'out', label: 'bool', type: 'scalar', dataType: 'bool' })
    expect(literalOutputPort('Date')).toEqual({ id: 'out', label: 'date', type: 'scalar', dataType: 'date' })
  })

  it('labels a geometry port with the concrete geometry name', () => {
    expect(literalOutputPort('Point')).toEqual({ id: 'out', label: 'Point', type: 'geometry', dataType: 'Point' })
    expect(literalOutputPort('MultiPolygon')).toEqual({
      id: 'out',
      label: 'MultiPolygon',
      type: 'geometry',
      dataType: 'MultiPolygon',
    })
  })

  it('falls back to str for an unknown type name', () => {
    expect(literalOutputPort('Whatever')).toEqual({ id: 'out', label: 'str', type: 'scalar', dataType: 'str' })
  })

  it('labels the port with the configured value when one is set', () => {
    expect(literalOutputPort('Integer', '42')).toEqual({ id: 'out', label: '42', type: 'scalar', dataType: 'int' })
    expect(literalOutputPort('Integer', 42)).toEqual({ id: 'out', label: '42', type: 'scalar', dataType: 'int' })
    expect(literalOutputPort('String', '')).toEqual({ id: 'out', label: 'str', type: 'scalar', dataType: 'str' })
  })
})

describe('literal value placeholder', () => {
  it('shows a WKT example as the placeholder for every geometry type', () => {
    for (const type of UML_GEOMETRY_TYPES) {
      const placeholders = mappingRegistry.byType.const.placeholders?.({ type, value: '' })
      expect(placeholders?.value.startsWith(type.toUpperCase()), `${type} WKT`).toBe(true)
    }
  })
})

describe('literalTypeOf', () => {
  it('reads a Literal saved with the retired Json type as String', () => {
    expect(literalTypeOf('Json')).toBe('String')
  })

  it('keeps every other type, and defaults a missing one to String', () => {
    expect(literalTypeOf('Integer')).toBe('Integer')
    expect(literalTypeOf('Point')).toBe('Point')
    expect(literalTypeOf(undefined)).toBe('String')
  })
})
