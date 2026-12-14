import { describe, expect, it } from 'vitest'

import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from './common'
import { DATASINK_TYPES, DataStorageFormSchema, dataStorageFormSchemaFor } from './datasinks'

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

describe('dataStorageFormSchemaFor', () => {
  const NEW_ENTITY_TYPE = {
    dataStructureVersionKey: 'ds-1/v-1',
    element: 'urn:test:element:1',
    entityType: 'WeatherObserved',
  }
  const parse = (dataSinkType: keyof typeof DATASINK_TYPES, entityTypes: unknown[]) =>
    dataStorageFormSchemaFor(dataSinkType).safeParse({ name: 'Test Storage 1', description: '', entityTypes })
  const messagesOf = (result: ReturnType<typeof parse>) => result.error?.issues.map(issue => issue.message) ?? []

  it('accepts an NGSI-LD storage with one valid entity type', () => {
    expect(parse(DATASINK_TYPES.NGSI_LD, [NEW_ENTITY_TYPE]).success).toBe(true)
  })

  it('needs at least one entity type for an NGSI-LD storage but none for a sensor storage', () => {
    expect(messagesOf(parse(DATASINK_TYPES.NGSI_LD, []))).toEqual(['dataStorages.modal.entityTypesRequired'])
    expect(parse(DATASINK_TYPES.FROST, []).success).toBe(true)
  })

  it('rejects a name that breaks the naming rule', () => {
    expect(messagesOf(parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, entityType: '1Weather' }]))).toEqual([
      'dataStorages.messages.entityTypeInvalid',
    ])
    expect(
      messagesOf(parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, entityType: `A${'b'.repeat(63)}` }])),
    ).toContain('dataStorages.messages.entityTypeInvalid')
  })

  it('rejects a term of the NGSI-LD core context', () => {
    expect(messagesOf(parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, entityType: 'Feature' }]))).toEqual([
      'dataStorages.messages.entityTypeCoreTerm',
    ])
  })

  it('rejects a name that a second entity type of the list has too', () => {
    const result = parse(DATASINK_TYPES.NGSI_LD, [
      NEW_ENTITY_TYPE,
      { ...NEW_ENTITY_TYPE, dataStructureVersionKey: 'ds-2/v-1' },
    ])
    expect(result.error?.issues).toEqual([
      expect.objectContaining({
        path: ['entityTypes', 1, 'entityType'],
        message: 'dataStorages.messages.entityTypeExists',
      }),
    ])
  })

  it('does not check the name of a saved entity type', () => {
    expect(
      parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, id: 'entity-type-1', entityType: 'Feature' }]).success,
    ).toBe(true)
  })

  it('does not check the locked name and description in the edit mode', () => {
    const longName = 'a'.repeat(MAX_NAME_LENGTH + 1)
    const values = {
      name: longName,
      description: 'b'.repeat(MAX_DESCRIPTION_LENGTH + 1),
      entityTypes: [NEW_ENTITY_TYPE],
    }
    expect(dataStorageFormSchemaFor(DATASINK_TYPES.NGSI_LD, true).safeParse(values).success).toBe(true)
    expect(dataStorageFormSchemaFor(DATASINK_TYPES.NGSI_LD).safeParse(values).success).toBe(false)
  })

  it('needs a Data structure for a new entity type but not for a saved one', () => {
    const withoutDataStructure = { ...NEW_ENTITY_TYPE, dataStructureVersionKey: '' }
    expect(parse(DATASINK_TYPES.NGSI_LD, [withoutDataStructure]).error?.issues).toEqual([
      expect.objectContaining({
        path: ['entityTypes', 0, 'dataStructureVersionKey'],
        message: 'common.errors.required',
      }),
    ])
    expect(parse(DATASINK_TYPES.NGSI_LD, [{ ...withoutDataStructure, id: 'entity-type-1' }]).success).toBe(true)
  })
})
