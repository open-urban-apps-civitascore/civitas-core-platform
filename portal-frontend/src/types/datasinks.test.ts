import { describe, expect, it } from 'vitest'

import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from './common'
import { DATASINK_TYPES, DataStorageFormSchema } from './datasinks'

describe('DATASINK_TYPES', () => {
  it('offers exactly the FROST, PostGIS and NGSI-LD sink templates', () => {
    expect(DATASINK_TYPES).toEqual({
      FROST: 'FROST',
      POSTGIS: 'POSTGIS',
      NGSI_LD: 'NGSI_LD',
    })
  })
})

describe('DataStorageFormSchema', () => {
  const parse = (name: string, description = '') => DataStorageFormSchema.safeParse({ name, description })

  it('trims the name and the description', () => {
    expect(parse('  Test Storage 1  ', '  Holds sensor data  ').data).toEqual({
      name: 'Test Storage 1',
      description: 'Holds sensor data',
    })
  })

  it('rejects a name of blanks only', () => {
    expect(parse('   ').success).toBe(false)
  })

  it('accepts a name of the maximum length, also with blanks around it', () => {
    expect(parse('a'.repeat(MAX_NAME_LENGTH)).success).toBe(true)
    expect(parse(`  ${'a'.repeat(MAX_NAME_LENGTH)}  `).success).toBe(true)
  })

  it('rejects a name beyond the maximum length', () => {
    expect(parse('a'.repeat(MAX_NAME_LENGTH + 1)).success).toBe(false)
  })

  it('accepts an empty description and rejects one beyond the maximum length', () => {
    expect(parse('Test Storage 1', '').success).toBe(true)
    expect(parse('Test Storage 1', 'a'.repeat(MAX_DESCRIPTION_LENGTH)).success).toBe(true)
    expect(parse('Test Storage 1', 'a'.repeat(MAX_DESCRIPTION_LENGTH + 1)).success).toBe(false)
  })
})
