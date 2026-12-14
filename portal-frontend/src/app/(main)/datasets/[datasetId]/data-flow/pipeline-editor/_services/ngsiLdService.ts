import { isNgsiLdNodeData, type NgsiLdNodeData } from '../_types/nodes'
import type { PipelineSession } from '../_types/session'

/** Mirrors the `entityType` pattern of the NGSI_LD sink schema. */
const NGSI_LD_ENTITY_TYPE_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,62}$/
export const MAX_NGSI_LD_ENTITY_TYPE_LENGTH = 63

// Terms of the NGSI-LD core context v1.9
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

// The versioned URN or the composite key identifies the version
export type NgsiLdDataStructureVersion = Pick<NgsiLdNodeData, 'dataStructureVersionId' | 'dataStructureUrn'>

// Nodes without a comparable version count as the same
export const isSameDataStructureVersion = (a: NgsiLdDataStructureVersion, b: NgsiLdDataStructureVersion): boolean => {
  if (a.dataStructureUrn && b.dataStructureUrn) return a.dataStructureUrn === b.dataStructureUrn
  if (a.dataStructureVersionId && b.dataStructureVersionId) return a.dataStructureVersionId === b.dataStructureVersionId
  return true
}

/** A use of an NGSI-LD entity type by an NGSI-LD storage node in another place of the dataset. */
export interface NgsiLdEntityTypeUsage extends NgsiLdDataStructureVersion {
  pipelineName: string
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
              dataStructureVersionId: node.data.dataStructureVersionId,
              dataStructureUrn: node.data.dataStructureUrn,
              data: node.data,
            },
          ]
        : [],
    ),
  )

// The first use with another version, or null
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
    const { pipelineName, dataStructureVersionId, dataStructureUrn } = usage
    usages[usage.entityType] = [
      ...(usages[usage.entityType] ?? []),
      { pipelineName, dataStructureVersionId, dataStructureUrn },
    ]
  }
  return usages
}

// The pipeline with another version of this entity type, or null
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

/** An NGSI-LD storage node is configured with a data structure and a valid entity type. */
export const isNgsiLdNodeConfigured = (
  data: Pick<NgsiLdNodeData, 'dataStructureVersionId' | 'ngsiLdEntityType'>,
): boolean => !!data.dataStructureVersionId && isValidNgsiLdEntityType(data.ngsiLdEntityType)
