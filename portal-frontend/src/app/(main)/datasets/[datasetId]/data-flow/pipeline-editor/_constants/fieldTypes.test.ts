import { describe, expect, it } from 'vitest'

import { PRIMITIVE_TYPES } from '@/components/datastructure-editor/constants/attributeTypes'

import { PRIMITIVE } from './fieldTypes'

describe('PRIMITIVE', () => {
  // A primitive added to PRIMITIVE_TYPES without a PRIMITIVE entry would be silently mistyped as a
  // plain string where PRIMITIVE is consulted (the Literal node's output port).
  it('has an explicit engine subtype for every primitive type', () => {
    for (const type of PRIMITIVE_TYPES) {
      expect(Object.hasOwn(PRIMITIVE, type), `PRIMITIVE is missing an entry for '${type}'`).toBe(true)
    }
  })
})
