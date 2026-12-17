import {
  type DataSink,
  DATASINK_STATUS,
  DATASINK_TYPES,
  type DataSinkEntityType,
  type DataSinkEntityTypeFormData,
  type DataSinkEntityTypeInput,
  type DataSinkTable,
  type DataSinkTableInput,
  type DataSinkType,
  type DataStorageFormValues,
  type GeoTableFormData,
} from '@/types/datasinks'
import type { DatastructureVersionSummary } from '@/types/datastructures'
import { activeTablesOf } from '@/utils/dataStorages'

export const compositeKeyOf = (version: DatastructureVersionSummary | undefined) =>
  version ? `${version.dataStructureId}/${version.id}` : ''

export const emptyEntityType = (): DataSinkEntityTypeFormData => ({
  dataStructureVersionKey: '',
  element: '',
  entityType: '',
})

export const emptyTable = (): GeoTableFormData => ({ dataStructureVersionKey: '', element: '', name: '' })

export const scheduledTablesOf = (dataSink: DataSink | undefined): DataSinkTable[] =>
  (dataSink?.configuration.tables ?? []).filter(table => table.status === DATASINK_STATUS.SCHEDULED_FOR_DELETION)

/** Names that tables scheduled for deletion keep, including removed provisioned tables of the open dialog. */
export const reservedTableNamesOf = (
  dataSink: DataSink | undefined,
  removedTableIds: ReadonlySet<string> = new Set(),
): string[] =>
  (dataSink?.configuration.tables ?? [])
    .filter(
      table =>
        table.status === DATASINK_STATUS.SCHEDULED_FOR_DELETION ||
        (table.status === DATASINK_STATUS.PROVISIONED && removedTableIds.has(table.id)),
    )
    .map(table => table.name)

interface InitialValuesOptions {
  dataSinkType: DataSinkType
  dataSink: DataSink | undefined
  isNewEntityTypeAppended: boolean
  isNewTableAppended: boolean
}

const initialEntityTypes = (options: InitialValuesOptions): DataSinkEntityTypeFormData[] => {
  const { dataSinkType, dataSink, isNewEntityTypeAppended } = options
  if (dataSinkType !== DATASINK_TYPES.NGSI_LD) return []
  const savedEntityTypes: DataSinkEntityTypeFormData[] = (dataSink?.configuration.entityTypes ?? []).map(
    ({ id, entityType, element, dataStructureVersion }) => ({
      id,
      entityType,
      element,
      dataStructureVersionKey: compositeKeyOf(dataStructureVersion),
    }),
  )
  if (savedEntityTypes.length === 0 || isNewEntityTypeAppended) return [...savedEntityTypes, emptyEntityType()]
  return savedEntityTypes
}

const initialTables = (options: InitialValuesOptions): GeoTableFormData[] => {
  const { dataSinkType, dataSink, isNewTableAppended } = options
  if (dataSinkType !== DATASINK_TYPES.POSTGIS) return []
  if (!dataSink) return [emptyTable()]
  const savedTables: GeoTableFormData[] = activeTablesOf(dataSink).map(
    ({ id, name, element, dataStructureVersion }) => ({
      id,
      name,
      savedName: name,
      element: element ?? '',
      dataStructureVersionKey: compositeKeyOf(dataStructureVersion),
    }),
  )
  if (isNewTableAppended) return [...savedTables, emptyTable()]
  return savedTables
}

export const initialFormValues = (options: InitialValuesOptions): DataStorageFormValues => {
  const { dataSink } = options
  return {
    name: dataSink?.name ?? '',
    description: dataSink?.description ?? '',
    entityTypes: initialEntityTypes(options),
    tables: initialTables(options),
  }
}

export const toEntityTypeInputs = (entityTypes: DataSinkEntityTypeFormData[]): DataSinkEntityTypeInput[] =>
  entityTypes.map(({ id, entityType, element }) => (id ? { id, entityType, element } : { entityType, element }))

export const toTableInputs = (tables: GeoTableFormData[]): DataSinkTableInput[] =>
  tables.map(({ id, name, element }) => (id ? { id, name, element } : { name, element }))

/** Adds the active tables that were saved after the modal opened, so that the update keeps them. */
export const withTablesAddedMeanwhile = (
  inputs: DataSinkTableInput[],
  latestTables: DataSinkTable[],
  removedTableIds: ReadonlySet<string>,
): DataSinkTableInput[] => {
  const sentIds = new Set(inputs.map(input => input.id))
  const addedMeanwhile = latestTables.filter(table => !sentIds.has(table.id) && !removedTableIds.has(table.id))
  return [...inputs, ...addedMeanwhile.map(({ id, name, element }) => ({ id, name, element: element ?? '' }))]
}

/** Whether a saved table of the inputs is no longer active in the latest storage. */
export const hasTablesRemovedMeanwhile = (inputs: DataSinkTableInput[], latestTables: DataSinkTable[]): boolean => {
  const latestIds = new Set(latestTables.map(table => table.id))
  return inputs.some(input => input.id !== undefined && !latestIds.has(input.id))
}

/** Adds the entity types that were saved after the modal opened, so that the update keeps them. */
export const withEntityTypesAddedMeanwhile = (
  inputs: DataSinkEntityTypeInput[],
  latestEntityTypes: DataSinkEntityType[],
): DataSinkEntityTypeInput[] => {
  const sentIds = new Set(inputs.map(input => input.id))
  const addedMeanwhile = latestEntityTypes.filter(entityType => !sentIds.has(entityType.id))
  return [...inputs, ...addedMeanwhile.map(({ id, entityType, element }) => ({ id, entityType, element }))]
}

export const removedTablesOf = (dataSink: DataSink | undefined, tables: GeoTableFormData[]): DataSinkTable[] => {
  const keptIds = new Set(tables.map(table => table.id))
  return activeTablesOf(dataSink).filter(table => !keptIds.has(table.id))
}
