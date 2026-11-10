import { isNgsiLdNodeData, type NgsiLdNodeData } from '../_types/nodes'
import type { Pipeline, PipelineNode } from '../_types/pipeline'
import type { PipelineSession } from '../_types/session'

/** Mirrors the `entityType` pattern of the NGSI_LD sink schema. */
const NGSI_LD_ENTITY_TYPE_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,62}$/
export const MAX_NGSI_LD_ENTITY_TYPE_LENGTH = 63

const NGSI_LD_CORE_TERMS = new Set([
  'ngsi-ld',
  'geojson',
  'id',
  'type',
  'Attribute',
  'AttributeList',
  'ContextSourceIdentity',
  'ContextSourceNotification',
  'ContextSourceRegistration',
  'Date',
  'DateTime',
  'EntityMap',
  'EntityType',
  'EntityTypeInfo',
  'EntityTypeList',
  'ExecutionResultDetails',
  'Feature',
  'FeatureCollection',
  'GeoProperty',
  'GeometryCollection',
  'JsonProperty',
  'LanguageProperty',
  'LineString',
  'ListProperty',
  'ListRelationship',
  'MultiLineString',
  'MultiPoint',
  'MultiPolygon',
  'Notification',
  'Point',
  'Polygon',
  'Property',
  'Relationship',
  'Snapshot',
  'SnapshotNotification',
  'Subscription',
  'TemporalProperty',
  'Time',
  'VocabProperty',
  'accept',
  'aggrParams',
  'aggrMethods',
  'aggrPeriodDuration',
  'attributeCount',
  'attributeDetails',
  'attributeList',
  'attributeName',
  'attributeNames',
  'attributeTypes',
  'attributes',
  'attrs',
  'avg',
  'bbox',
  'cacheDuration',
  'collation',
  'containedBy',
  'contextSourceAlias',
  'contextSourceExtras',
  'contextSourceInfo',
  'contextSourceTimeAt',
  'contextSourceUptime',
  'cooldown',
  'coordinates',
  'createdAt',
  'csf',
  'data',
  'dataset',
  'datasetId',
  'deletedAt',
  'description',
  'detail',
  'distinctCount',
  'endAt',
  'endTimeAt',
  'endpoint',
  'entities',
  'entity',
  'entityCount',
  'entityId',
  'entityList',
  'entityMap',
  'entityMapLifetime',
  'error',
  'errors',
  'expandValues',
  'expiresAt',
  'features',
  'format',
  'geoQ',
  'geometry',
  'geoproperty',
  'georel',
  'idPattern',
  'information',
  'instanceId',
  'isActive',
  'join',
  'joinLevel',
  'json',
  'jsonKeys',
  'jsonldContext',
  'jsons',
  'key',
  'lang',
  'languageMap',
  'languageMaps',
  'langString',
  'lastFailure',
  'lastN',
  'lastNotification',
  'lastSuccess',
  'lastUsedAt',
  'linkedMaps',
  'localOnly',
  'location',
  'management',
  'managementInterval',
  'max',
  'min',
  'mode',
  'modifiedAt',
  'ngsildproof',
  'ngsildConformance',
  'notification',
  'notificationTrigger',
  'notifiedAt',
  'notifierInfo',
  'notUpdated',
  'object',
  'objectList',
  'objectLists',
  'objects',
  'objectType',
  'observationInterval',
  'observationSpace',
  'observedAt',
  'omit',
  'operations',
  'operationSpace',
  'orderBy',
  'ordering',
  'pick',
  'previousJson',
  'previousLanguageMap',
  'previousObject',
  'previousObjectList',
  'previousValue',
  'previousValueList',
  'previousVocab',
  'problemDetails',
  'properties',
  'propertyNames',
  'q',
  'reason',
  'receiverInfo',
  'refreshRate',
  'registrationId',
  'registrationName',
  'relationshipNames',
  'resultStatus',
  'scope',
  'scopeQ',
  'showChanges',
  'snapshotId',
  'snapshotLifetime',
  'snapshotPriority',
  'snapshotQueries',
  'snapshotQueriesDetails',
  'snapshotStatus',
  'snapshotTemporalQueries',
  'snapshotTemporalQueriesDetails',
  'splitEntities',
  'startAt',
  'status',
  'stddev',
  'subscriptionId',
  'subscriptionName',
  'success',
  'sum',
  'sumsq',
  'sysAttrs',
  'temporalQ',
  'tenant',
  'throttling',
  'timeAt',
  'timeInterval',
  'timeout',
  'timeproperty',
  'timerel',
  'timesFailed',
  'timesSent',
  'title',
  'totalCount',
  'triggerReason',
  'typeList',
  'typeName',
  'typeNames',
  'unchanged',
  'unitCode',
  'updated',
  'uri',
  'value',
  'valueList',
  'valueLists',
  'values',
  'valueType',
  'vocab',
  'vocabs',
  'watchedAttributes',
])

export const isNgsiLdCoreTerm = (entityType: string): boolean => NGSI_LD_CORE_TERMS.has(entityType)

export const isValidNgsiLdEntityType = (entityType: string): boolean =>
  NGSI_LD_ENTITY_TYPE_PATTERN.test(entityType) && !isNgsiLdCoreTerm(entityType)

// Empty when no valid character is left
export const toNgsiLdEntityType = (name: string): string => {
  const words = name.split(/[^A-Za-z0-9_]+/).filter(Boolean)
  const pascalCase = words.map(word => `${word.charAt(0).toUpperCase()}${word.slice(1)}`).join('')
  return pascalCase.replace(/^[^A-Za-z]+/, '').slice(0, MAX_NGSI_LD_ENTITY_TYPE_LENGTH)
}

/**
 * The data structure version of an NGSI-LD storage node. The versioned URN is the `element` of the
 * sink configuration, which the backend compares (D6). The composite key identifies the version too.
 */
export type NgsiLdDataStructureVersion = Pick<NgsiLdNodeData, 'dataStructureVersionId' | 'dataStructureUrn'>

/**
 * Whether two nodes use the same data structure version. The check compares the versioned URNs when
 * both nodes have one, else the composite keys. A node without a version has no conflict yet: the
 * rule "node not configured" reports it.
 */
export const isSameDataStructureVersion = (a: NgsiLdDataStructureVersion, b: NgsiLdDataStructureVersion): boolean => {
  if (a.dataStructureUrn && b.dataStructureUrn) return a.dataStructureUrn === b.dataStructureUrn
  if (a.dataStructureVersionId && b.dataStructureVersionId) return a.dataStructureVersionId === b.dataStructureVersionId
  return true
}

/** A use of an NGSI-LD entity type by an NGSI-LD storage node in another place of the dataset. */
export interface NgsiLdEntityTypeUsage extends NgsiLdDataStructureVersion {
  pipelineName: string
  /** The saved Data storage the node writes into; absent for a node that is not saved yet. */
  dataSinkId?: string
}

/** Entity type → the uses of it. */
export type NgsiLdEntityTypeUsages = Readonly<Record<string, readonly NgsiLdEntityTypeUsage[]>>

interface NgsiLdUsage extends NgsiLdEntityTypeUsage {
  entityType: string
  sessionId: string
  nodeId: string
  data: NgsiLdNodeData
}

const ngsiLdUsages = (sessions: readonly PipelineSession[]): NgsiLdUsage[] =>
  sessions.flatMap(session =>
    session.pipeline.nodes.flatMap(node =>
      isNgsiLdNodeData(node.data) && node.data.ngsiLdEntityType
        ? [
            {
              sessionId: session.id,
              nodeId: node.id,
              pipelineName: session.pipeline.name || session.name,
              entityType: node.data.ngsiLdEntityType,
              dataSinkId: node.data.entityId,
              dataStructureVersionId: node.data.dataStructureVersionId,
              dataStructureUrn: node.data.dataStructureUrn,
              data: node.data,
            },
          ]
        : [],
    ),
  )

/**
 * Several NGSI-LD Data storages of a dataset can have the same entity type (decision D5), but they
 * must all use the same data structure version (decision D6). This gives the first use with another
 * version, or null.
 */
export const conflictingNgsiLdUsage = (
  usages: readonly NgsiLdEntityTypeUsage[] | undefined,
  version: NgsiLdDataStructureVersion,
): NgsiLdEntityTypeUsage | null => usages?.find(usage => !isSameDataStructureVersion(usage, version)) ?? null

/** The uses of each NGSI-LD entity type outside the given pipeline. */
export const ngsiLdEntityTypeUsagesOutsideSession = (
  sessions: readonly PipelineSession[],
  sessionId: string | null,
): NgsiLdEntityTypeUsages => {
  const usages: Record<string, NgsiLdEntityTypeUsage[]> = {}
  for (const usage of ngsiLdUsages(sessions)) {
    if (usage.sessionId === sessionId) continue
    const { pipelineName, dataSinkId, dataStructureVersionId, dataStructureUrn } = usage
    usages[usage.entityType] = [
      ...(usages[usage.entityType] ?? []),
      { pipelineName, dataSinkId, dataStructureVersionId, dataStructureUrn },
    ]
  }
  return usages
}

/**
 * The pipeline with another NGSI-LD storage node that uses this entity type with another data
 * structure version than the given node (decision D6), or null.
 */
export const ngsiLdEntityTypeVersionConflictOutsideNode = (
  sessions: readonly PipelineSession[],
  nodeId: string,
  entityType: string,
  version: NgsiLdDataStructureVersion,
): string | null => {
  if (entityType === '') return null
  const usages = ngsiLdUsages(sessions).filter(usage => usage.nodeId !== nodeId && usage.entityType === entityType)
  return conflictingNgsiLdUsage(usages, version)?.pipelineName ?? null
}

/** The fields of an NGSI-LD storage node that describe its Data storage, the same in every pipeline using it. */
export type NgsiLdStorageFields = Pick<
  NgsiLdNodeData,
  'entityId' | 'configurationUrn' | 'dataStructureVersionId' | 'dataStructureUrn' | 'ngsiLdEntityType' | 'configured'
>

export const ngsiLdStorageFields = (data: NgsiLdNodeData): NgsiLdStorageFields => ({
  entityId: data.entityId,
  configurationUrn: data.configurationUrn,
  dataStructureVersionId: data.dataStructureVersionId,
  dataStructureUrn: data.dataStructureUrn,
  ngsiLdEntityType: data.ngsiLdEntityType,
  configured: data.configured,
})

/** A saved NGSI-LD Data storage of another pipeline that a new node can write into as well. */
export interface SharableNgsiLdStorage {
  pipelineName: string
  fields: NgsiLdStorageFields
}

/**
 * The saved NGSI-LD Data storage with this entity type that another pipeline writes into, or null.
 * Only a node without its own saved Data storage can join it.
 */
export const sharableNgsiLdStorage = (
  sessions: readonly PipelineSession[],
  sessionId: string | null,
  node: { id: string; data: NgsiLdNodeData },
): SharableNgsiLdStorage | null => {
  const { entityId, ngsiLdEntityType } = node.data
  if (entityId || ngsiLdEntityType === '') return null
  const usage = ngsiLdUsages(sessions).find(
    candidate =>
      candidate.sessionId !== sessionId && candidate.entityType === ngsiLdEntityType && !!candidate.dataSinkId,
  )
  return usage ? { pipelineName: usage.pipelineName, fields: ngsiLdStorageFields(usage.data) } : null
}

/**
 * Whether a node update changes the Data storage of an NGSI-LD storage node. Other pipelines that
 * write into the same Data storage then take the same change.
 */
export const isNgsiLdStorageChange = (updates: Record<string, unknown>): boolean =>
  ['dataStructureVersionId', 'dataStructureUrn', 'ngsiLdEntityType'].some(key => key in updates)

/** The names of the other pipelines that write into this saved NGSI-LD Data storage. */
export const pipelinesSharingNgsiLdStorage = (
  sessions: readonly PipelineSession[],
  sessionId: string | null,
  dataSinkId: string | undefined,
): string[] => {
  if (!dataSinkId) return []
  const sharing = ngsiLdUsages(sessions).filter(
    usage => usage.sessionId !== sessionId && usage.dataSinkId === dataSinkId,
  )
  return [...new Set(sharing.map(usage => usage.pipelineName))]
}

/**
 * The configurationUrn of the saved NGSI-LD Data storage, from the first node of these pipelines
 * that writes into it, or undefined.
 */
export const ngsiLdStorageConfigurationUrn = (
  pipelines: readonly Pipeline[],
  dataSinkId: string,
): string | undefined => {
  for (const pipeline of pipelines) {
    for (const node of pipeline.nodes) {
      if (isNgsiLdNodeData(node.data) && node.data.entityId === dataSinkId && node.data.configurationUrn) {
        return node.data.configurationUrn
      }
    }
  }
  return undefined
}

/**
 * The pipeline with these Data storage fields on every NGSI-LD storage node that writes into the
 * same Data storage. The same pipeline object when no node changes.
 */
export const withSharedNgsiLdStorage = (pipeline: Pipeline, fields: NgsiLdStorageFields): Pipeline => {
  const fieldsJson = JSON.stringify(fields)
  let hasChanged = false
  const nodes = pipeline.nodes.map(node => {
    if (!isNgsiLdNodeData(node.data) || node.data.entityId !== fields.entityId) return node
    if (JSON.stringify(ngsiLdStorageFields(node.data)) === fieldsJson) return node
    hasChanged = true
    return { ...node, data: { ...node.data, ...fields } } as PipelineNode
  })
  return hasChanged ? { ...pipeline, nodes } : pipeline
}

/** An NGSI-LD storage node is configured with a data structure and a valid entity type. */
export const isNgsiLdNodeConfigured = (
  data: Pick<NgsiLdNodeData, 'dataStructureVersionId' | 'ngsiLdEntityType'>,
): boolean => !!data.dataStructureVersionId && isValidNgsiLdEntityType(data.ngsiLdEntityType)
