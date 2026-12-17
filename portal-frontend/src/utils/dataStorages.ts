import {
  DataSink,
  DATASINK_STATUS,
  DATASINK_TYPES,
  DataSinkEntityType,
  DataSinkTable,
  DataSinkType,
} from '@/types/datasinks'
import { API_STANDARDS, API_TYPE_QUERY, ApiStandard, ApiTypeQuery, NamedApi } from '@/types/namedApis'

/** The API standard that exposes a Data storage of each type. */
export const API_STANDARD_BY_DATASINK_TYPE: Record<DataSinkType, ApiStandard> = {
  [DATASINK_TYPES.FROST]: API_STANDARDS.STA,
  [DATASINK_TYPES.POSTGIS]: API_STANDARDS.OWS,
  [DATASINK_TYPES.NGSI_LD]: API_STANDARDS.NGSI_LD,
}

/** The API-type query parameter of the create-API route for a Data storage of each type. */
export const API_TYPE_QUERY_BY_DATASINK_TYPE: Record<DataSinkType, ApiTypeQuery> = {
  [DATASINK_TYPES.FROST]: API_TYPE_QUERY.SENSORTHINGS,
  [DATASINK_TYPES.POSTGIS]: API_TYPE_QUERY.OWS,
  [DATASINK_TYPES.NGSI_LD]: API_TYPE_QUERY.NGSI_LD,
}

/** A Data storage is active while it is not scheduled for deletion. */
export const isActiveDataSink = (dataSink: DataSink): boolean =>
  dataSink.status !== DATASINK_STATUS.SCHEDULED_FOR_DELETION

/** The named APIs that expose a Data storage: those with the storage type's API standard. */
export const apisOfDataSink = (dataSink: DataSink, apis: NamedApi[]): NamedApi[] =>
  apis.filter(api => api.standard === API_STANDARD_BY_DATASINK_TYPE[dataSink.dataSinkType])

/**
 * The Data storage of a type, including one that is scheduled for deletion. A Dataset has at most
 * one storage per type, so there is never more than one match.
 */
export const dataSinkOfType = (dataSinks: DataSink[], type: DataSinkType): DataSink | undefined =>
  dataSinks.find(dataSink => dataSink.dataSinkType === type)

/** The types out of `types` without a storage; one scheduled for deletion still counts. */
export const creatableDataSinkTypes = (dataSinks: DataSink[], types: DataSinkType[]): DataSinkType[] =>
  types.filter(type => !dataSinkOfType(dataSinks, type))

/** The active Data storage of a type, or undefined when none is active. */
export const activeDataSinkOfType = (dataSinks: DataSink[], type: DataSinkType): DataSink | undefined =>
  dataSinks.find(dataSink => dataSink.dataSinkType === type && isActiveDataSink(dataSink))

/** The tables of a Data storage that are not scheduled for deletion. */
export const activeTablesOf = (dataSink: DataSink | undefined): DataSinkTable[] =>
  (dataSink?.configuration.tables ?? []).filter(table => table.status !== DATASINK_STATUS.SCHEDULED_FOR_DELETION)

/** The entity types of a Data storage that are not scheduled for deletion. */
export const activeEntityTypesOf = (dataSink: DataSink | undefined): DataSinkEntityType[] =>
  (dataSink?.configuration.entityTypes ?? []).filter(
    entityType => entityType.status !== DATASINK_STATUS.SCHEDULED_FOR_DELETION,
  )

/** The entity type of a Data storage with the given id, or undefined. */
export const entityTypeOfId = (dataSink: DataSink | undefined, entityTypeId: string): DataSinkEntityType | undefined =>
  dataSink?.configuration.entityTypes.find(entityType => entityType.id === entityTypeId)

/** The table of a Data storage with the given id, or undefined. */
export const tableOfId = (dataSink: DataSink | undefined, tableId: string): DataSinkTable | undefined =>
  dataSink?.configuration.tables.find(table => table.id === tableId)

type PipelineWithModel = { id: string; name: string; model?: object | null }
type SinkReference = { tableId?: string; entityTypeId?: string }

const sinkReferencesOf = (pipeline: PipelineWithModel): SinkReference[] =>
  (pipeline.model as { nodes?: SinkReference[] } | null | undefined)?.nodes ?? []

export const pipelinesUsingTable = <P extends PipelineWithModel>(pipelines: P[], tableId: string): P[] =>
  pipelines.filter(pipeline => sinkReferencesOf(pipeline).some(node => node.tableId === tableId))

export const pipelinesUsingEntityType = <P extends PipelineWithModel>(pipelines: P[], entityTypeId: string): P[] =>
  pipelines.filter(pipeline => sinkReferencesOf(pipeline).some(node => node.entityTypeId === entityTypeId))

// A table or entity type scheduled for deletion is provisioned until the next release.
const holdsData = (item: { status: string }) => item.status !== DATASINK_STATUS.CONFIGURED

export const holdsProvisionedData = (dataSink: DataSink): boolean =>
  dataSink.status === DATASINK_STATUS.PROVISIONED ||
  dataSink.configuration.tables.some(holdsData) ||
  dataSink.configuration.entityTypes.some(holdsData)

export const isUsedByPipeline = (dataSink: DataSink): boolean =>
  dataSink.pipelineIds.length > 0 || dataSink.inUseByPipeline
