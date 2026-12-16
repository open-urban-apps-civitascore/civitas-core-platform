import { describe, expect, it } from 'vitest'

import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from './common'
import {
  DATASINK_TYPES,
  DataStorageFormSchema,
  dataStorageFormSchemaFor,
  MAX_MAIN_TABLE_NAME_LENGTH,
} from './datasinks'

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
    dataStorageFormSchemaFor(dataSinkType).safeParse({
      name: 'Test Storage 1',
      description: '',
      entityTypes,
      tables: [],
    })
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

  it('reports no duplicate for two entity types that are still empty', () => {
    const empty = { ...NEW_ENTITY_TYPE, dataStructureVersionKey: '', element: '', entityType: '' }
    expect(messagesOf(parse(DATASINK_TYPES.NGSI_LD, [empty, empty]))).not.toContain(
      'dataStorages.messages.entityTypeExists',
    )
  })

  it('does not check the name of a saved entity type', () => {
    expect(
      parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, id: 'entity-type-1', entityType: 'Feature' }]).success,
    ).toBe(true)
  })

  it('checks the name and the description in the edit mode as when creating', () => {
    const values = {
      name: 'a'.repeat(MAX_NAME_LENGTH + 1),
      description: 'b'.repeat(MAX_DESCRIPTION_LENGTH + 1),
      entityTypes: [NEW_ENTITY_TYPE],
      tables: [],
    }
    const issues = dataStorageFormSchemaFor(DATASINK_TYPES.NGSI_LD, { isEdit: true }).safeParse(values).error?.issues
    expect(issues?.map(({ path }) => path)).toEqual([['name'], ['description']])
  })

  it('reports a new entity type that its Data structure gives no valid name', () => {
    expect(parse(DATASINK_TYPES.NGSI_LD, [{ ...NEW_ENTITY_TYPE, entityType: '' }]).error?.issues).toEqual([
      expect.objectContaining({
        path: ['entityTypes', 0, 'dataStructureVersionKey'],
        message: 'dataStorages.modal.entityTypeNotDerivable',
      }),
    ])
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

describe('dataStorageFormSchemaFor — Geospatial tables', () => {
  const NEW_TABLE = { dataStructureVersionKey: 'ds-1/v-1', element: 'urn:test:element:1', name: 'stations' }
  const parse = (tables: unknown[], reservedTableNames: string[] = [], isEdit = false) =>
    dataStorageFormSchemaFor(DATASINK_TYPES.POSTGIS, { isEdit, reservedTableNames }).safeParse({
      name: 'Test Storage 1',
      description: '',
      entityTypes: [],
      tables,
    })
  const issuesOf = (result: ReturnType<typeof parse>) =>
    result.error?.issues.map(({ path, message }) => ({ path, message })) ?? []

  it('accepts a Geospatial storage with one valid table', () => {
    expect(parse([NEW_TABLE]).success).toBe(true)
  })

  it('needs at least one table when creating', () => {
    expect(issuesOf(parse([]))).toEqual([{ path: ['tables'], message: 'dataStorages.modal.tablesRequired' }])
  })

  it('accepts a saved storage without tables', () => {
    expect(parse([], [], true).success).toBe(true)
  })

  it.each([['Stations'], ['1stations'], ['stations-1'], ['a'.repeat(MAX_MAIN_TABLE_NAME_LENGTH + 1)]])(
    'rejects the main table name %s',
    name => {
      expect(issuesOf(parse([{ ...NEW_TABLE, name }]))).toEqual([
        { path: ['tables', 0, 'name'], message: 'dataStorages.modal.mainTableNameInvalid' },
      ])
    },
  )

  it('accepts a name of the maximum length with an underscore first', () => {
    expect(parse([{ ...NEW_TABLE, name: `_${'a'.repeat(MAX_MAIN_TABLE_NAME_LENGTH - 1)}` }]).success).toBe(true)
  })

  it('rejects a name another table of the list has, ignoring case', () => {
    const saved = { ...NEW_TABLE, id: 'table-1', name: 'Stations', savedName: 'Stations' }
    expect(issuesOf(parse([saved, NEW_TABLE]))).toEqual([
      { path: ['tables', 1, 'name'], message: 'dataStorages.modal.mainTableNameTaken' },
    ])
  })

  it('reports no duplicate for two tables that have no name yet', () => {
    const unnamed = { ...NEW_TABLE, name: '' }
    expect(issuesOf(parse([unnamed, unnamed])).map(issue => issue.message)).not.toContain(
      'dataStorages.modal.mainTableNameTaken',
    )
  })

  it('rejects a name a table scheduled for deletion keeps, ignoring case', () => {
    expect(issuesOf(parse([NEW_TABLE], ['STATIONS']))).toEqual([
      { path: ['tables', 0, 'name'], message: 'dataStorages.modal.mainTableNameTaken' },
    ])
  })

  it('needs a Data structure for a new table', () => {
    expect(issuesOf(parse([{ ...NEW_TABLE, dataStructureVersionKey: '' }]))).toEqual([
      { path: ['tables', 0, 'dataStructureVersionKey'], message: 'common.errors.required' },
    ])
  })

  it('checks nothing of a saved table with a Data structure version', () => {
    const saved = {
      id: 'table-1',
      dataStructureVersionKey: '',
      element: 'urn:test:element:1',
      name: 'Legacy-Table',
      savedName: 'Legacy-Table',
    }
    expect(parse([saved]).success).toBe(true)
  })

  it('checks the name of a saved table once it changes', () => {
    const saved = { ...NEW_TABLE, id: 'table-1', name: 'Legacy-Table-2', savedName: 'Legacy-Table' }
    expect(issuesOf(parse([saved]))).toEqual([
      { path: ['tables', 0, 'name'], message: 'dataStorages.modal.mainTableNameInvalid' },
    ])
  })

  it('needs a Data structure for a saved table without a Data structure version', () => {
    const saved = {
      id: 'table-1',
      dataStructureVersionKey: '',
      element: '',
      name: 'Legacy-Table',
      savedName: 'Legacy-Table',
    }
    expect(issuesOf(parse([saved]))).toEqual([
      { path: ['tables', 0, 'dataStructureVersionKey'], message: 'common.errors.required' },
    ])
    expect(parse([{ ...saved, dataStructureVersionKey: 'ds-1/v-1', element: 'urn:test:element:1' }]).success).toBe(true)
  })
})
