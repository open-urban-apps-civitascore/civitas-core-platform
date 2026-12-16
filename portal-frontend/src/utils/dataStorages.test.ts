import { describe, expect, it } from 'vitest'

import {
  type DataSink,
  DATASINK_STATUS,
  DATASINK_TYPES,
  type DataSinkEntityType,
  type DataSinkStatus,
  type DataSinkTable,
} from '@/types/datasinks'
import {
  activeDataSinkOfType,
  activeEntityTypesOf,
  activeTablesOf,
  creatableDataSinkTypes,
  dataSinkOfType,
  entityTypeOfId,
  holdsProvisionedData,
  isActiveDataSink,
  isUsedByPipeline,
  pipelinesUsingEntityType,
  pipelinesUsingTable,
  tableOfId,
} from '@/utils/dataStorages'

const table = (id: string, status: DataSinkStatus = DATASINK_STATUS.PROVISIONED): DataSinkTable => ({
  id,
  dataSetId: 'dataset-1',
  dataSinkId: 'storage-1',
  name: `Test Table ${id}`,
  element: 'urn:core:platform:civitas:datastructure:common:00000000-0000-0000-0000-000000000000:1.0.0',
  status,
  inUseByLayer: false,
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

const storage = (
  overrides: Partial<DataSink> & Pick<DataSink, 'dataSinkType'> & { tables?: DataSinkTable[] },
): DataSink => ({
  id: 'storage-1',
  dataSetId: 'dataset-1',
  name: 'Test Storage 1',
  pipelineIds: [],
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: { tables: overrides.tables ?? [], entityTypes: [] },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
  ...overrides,
})

describe('isActiveDataSink', () => {
  it.each([DATASINK_STATUS.CONFIGURED, DATASINK_STATUS.PROVISIONED])('is active while the status is %s', status => {
    expect(isActiveDataSink(storage({ dataSinkType: DATASINK_TYPES.POSTGIS, status }))).toBe(true)
  })

  it('is not active while scheduled for deletion', () => {
    expect(
      isActiveDataSink(
        storage({ dataSinkType: DATASINK_TYPES.POSTGIS, status: DATASINK_STATUS.SCHEDULED_FOR_DELETION }),
      ),
    ).toBe(false)
  })
})

describe('dataSinkOfType', () => {
  const frost = storage({ id: 'frost', dataSinkType: DATASINK_TYPES.FROST })
  const postgis = storage({ id: 'postgis', dataSinkType: DATASINK_TYPES.POSTGIS })

  it('returns the storage of the type', () => {
    expect(dataSinkOfType([frost, postgis], DATASINK_TYPES.POSTGIS)).toBe(postgis)
  })

  it('returns a storage of the type that is scheduled for deletion', () => {
    const doomed = storage({ dataSinkType: DATASINK_TYPES.NGSI_LD, status: DATASINK_STATUS.SCHEDULED_FOR_DELETION })
    expect(dataSinkOfType([frost, doomed], DATASINK_TYPES.NGSI_LD)).toBe(doomed)
  })

  it('returns undefined when no storage of the type exists', () => {
    expect(dataSinkOfType([frost], DATASINK_TYPES.NGSI_LD)).toBeUndefined()
  })
})

describe('creatableDataSinkTypes', () => {
  const OFFERED = [DATASINK_TYPES.FROST, DATASINK_TYPES.NGSI_LD]

  it('returns every offered type while the Dataset has no storage', () => {
    expect(creatableDataSinkTypes([], OFFERED)).toEqual(OFFERED)
  })

  it('leaves out a type the Dataset has a storage of', () => {
    expect(creatableDataSinkTypes([storage({ dataSinkType: DATASINK_TYPES.FROST })], OFFERED)).toEqual([
      DATASINK_TYPES.NGSI_LD,
    ])
  })

  it('leaves out a type whose storage is scheduled for deletion', () => {
    const scheduled = storage({ dataSinkType: DATASINK_TYPES.NGSI_LD, status: DATASINK_STATUS.SCHEDULED_FOR_DELETION })
    expect(creatableDataSinkTypes([scheduled], OFFERED)).toEqual([DATASINK_TYPES.FROST])
  })

  it('ignores a storage of a type that is not offered', () => {
    expect(creatableDataSinkTypes([storage({ dataSinkType: DATASINK_TYPES.POSTGIS })], OFFERED)).toEqual(OFFERED)
  })
})

describe('activeDataSinkOfType', () => {
  it('returns the active storage of the type', () => {
    const postgis = storage({ dataSinkType: DATASINK_TYPES.POSTGIS })
    expect(activeDataSinkOfType([postgis], DATASINK_TYPES.POSTGIS)).toBe(postgis)
  })

  it('returns undefined when the only storage of the type is scheduled for deletion', () => {
    const doomed = storage({ dataSinkType: DATASINK_TYPES.POSTGIS, status: DATASINK_STATUS.SCHEDULED_FOR_DELETION })
    expect(activeDataSinkOfType([doomed], DATASINK_TYPES.POSTGIS)).toBeUndefined()
  })

  it('returns undefined when no storage of the type exists', () => {
    expect(activeDataSinkOfType([], DATASINK_TYPES.FROST)).toBeUndefined()
  })
})

describe('activeTablesOf', () => {
  it('keeps the tables that are not scheduled for deletion', () => {
    const kept = table('t1')
    const doomed = table('t2', DATASINK_STATUS.SCHEDULED_FOR_DELETION)
    expect(activeTablesOf(storage({ dataSinkType: DATASINK_TYPES.POSTGIS, tables: [kept, doomed] }))).toEqual([kept])
  })

  it('returns an empty list for an undefined storage', () => {
    expect(activeTablesOf(undefined)).toEqual([])
  })
})

describe('tableOfId', () => {
  const kept = table('t1')
  const doomed = table('t2', DATASINK_STATUS.SCHEDULED_FOR_DELETION)
  const postgis = storage({ dataSinkType: DATASINK_TYPES.POSTGIS, tables: [kept, doomed] })

  it('finds the table by id, including one scheduled for deletion', () => {
    expect(tableOfId(postgis, 't1')).toBe(kept)
    expect(tableOfId(postgis, 't2')).toBe(doomed)
  })

  it('returns undefined for an unknown id or an undefined storage', () => {
    expect(tableOfId(postgis, 'nope')).toBeUndefined()
    expect(tableOfId(undefined, 't1')).toBeUndefined()
  })
})

describe('NGSI-LD entity types', () => {
  const entityType = (id: string, status: DataSinkStatus = DATASINK_STATUS.PROVISIONED): DataSinkEntityType => ({
    id,
    dataSinkId: 'storage-1',
    entityType: `TestType${id}`,
    element: 'urn:core:platform:civitas:datastructure:common:00000000-0000-0000-0000-000000000000:1.0.0',
    status,
    createdAt: '2026-01-01T00:00:00',
    modifiedAt: '2026-01-01T00:00:00',
  })
  const ngsiLd = (entityTypes: DataSinkEntityType[]): DataSink => ({
    ...storage({ dataSinkType: DATASINK_TYPES.NGSI_LD }),
    configuration: { tables: [], entityTypes },
  })

  it('activeEntityTypesOf leaves out entity types scheduled for deletion', () => {
    const kept = entityType('1')
    const scheduled = entityType('2', DATASINK_STATUS.SCHEDULED_FOR_DELETION)
    expect(activeEntityTypesOf(ngsiLd([kept, scheduled]))).toEqual([kept])
    expect(activeEntityTypesOf(undefined)).toEqual([])
  })

  it('entityTypeOfId finds an entity type also when it is scheduled for deletion', () => {
    const scheduled = entityType('2', DATASINK_STATUS.SCHEDULED_FOR_DELETION)
    expect(entityTypeOfId(ngsiLd([entityType('1'), scheduled]), '2')).toBe(scheduled)
    expect(entityTypeOfId(ngsiLd([]), '2')).toBeUndefined()
    expect(entityTypeOfId(undefined, '2')).toBeUndefined()
  })
})

describe('pipelines using a table or an entity type', () => {
  const pipeline = (id: string, nodes: object[] | undefined) => ({
    id,
    name: `Test Pipeline ${id}`,
    model: nodes && { nodes },
  })
  const pipelines = [
    pipeline('1', [{ id: 'n-1', kind: 'sink', tableId: 'table-1' }]),
    pipeline('2', [
      { id: 'n-2', kind: 'sink', entityTypeId: 'et-1' },
      { id: 'n-3', kind: 'sink', tableId: 'table-1' },
    ]),
    pipeline('3', [{ id: 'n-4', kind: 'source' }]),
    pipeline('4', undefined),
  ]

  it('finds the pipelines with a node that writes into the table', () => {
    expect(pipelinesUsingTable(pipelines, 'table-1').map(({ id }) => id)).toEqual(['1', '2'])
    expect(pipelinesUsingTable(pipelines, 'table-2')).toEqual([])
  })

  it('finds the pipelines with a node that writes into the entity type', () => {
    expect(pipelinesUsingEntityType(pipelines, 'et-1').map(({ id }) => id)).toEqual(['2'])
    expect(pipelinesUsingEntityType(pipelines, 'et-2')).toEqual([])
  })
})

describe('deleting a storage', () => {
  const sink = (overrides: Partial<DataSink> = {}): DataSink =>
    ({
      id: 'sink-1',
      status: DATASINK_STATUS.CONFIGURED,
      pipelineIds: [],
      inUseByPipeline: false,
      configuration: { tables: [], entityTypes: [] },
      ...overrides,
    }) as DataSink

  it('discards stored data when the storage, a table or an entity type is provisioned', () => {
    const provisioned = { status: DATASINK_STATUS.PROVISIONED }
    expect(holdsProvisionedData(sink())).toBe(false)
    expect(holdsProvisionedData(sink({ status: DATASINK_STATUS.PROVISIONED }))).toBe(true)
    expect(
      holdsProvisionedData(sink({ configuration: { tables: [provisioned as DataSinkTable], entityTypes: [] } })),
    ).toBe(true)
    expect(
      holdsProvisionedData(sink({ configuration: { tables: [], entityTypes: [provisioned as DataSinkEntityType] } })),
    ).toBe(true)
  })

  it('counts a table scheduled for deletion as stored data until the release', () => {
    const scheduled = { status: DATASINK_STATUS.SCHEDULED_FOR_DELETION } as DataSinkTable
    expect(holdsProvisionedData(sink({ configuration: { tables: [scheduled], entityTypes: [] } }))).toBe(true)
  })

  it('counts a storage as used while a pipeline links it', () => {
    expect(isUsedByPipeline(sink())).toBe(false)
    expect(isUsedByPipeline(sink({ pipelineIds: ['pipeline-1'] }))).toBe(true)
    expect(isUsedByPipeline(sink({ inUseByPipeline: true }))).toBe(true)
  })
})
