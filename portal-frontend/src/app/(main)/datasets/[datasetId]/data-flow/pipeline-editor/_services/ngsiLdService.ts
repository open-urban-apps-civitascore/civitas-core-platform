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

/** Same limits as the backend (`NotificationAllowlistPattern`). */
export const MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH = 2048
export const MAX_NOTIFICATION_ALLOWLIST_PATTERNS = 100

// scheme, host (letters, digits, '.', '-', '*'), optional port, optional path without '*', query, fragment or '@'
const ALLOWLIST_PATTERN = /^(https?):\/\/([A-Za-z0-9.*-]+)(?::(\d{1,5}))?(\/[^*\s?#@]*)?$/

// Anything but printable ASCII: whitespace (also a no-break space), control and non-ASCII characters
const NOT_PRINTABLE_ASCII = /[^\x21-\x7e]/

// A last label that a resolver can read as a number (decimal, octal or hexadecimal)
const NUMERIC_LABEL = /^(0x[0-9a-f]*|\d+)$/
const DOTTED_QUAD = /^\d{1,3}(\.\d{1,3}){3}$/
// A path segment '.' or '..', or an encoded dot, slash or backslash
const PATH_TRAVERSAL = /\.\.|(^|\/)\.(\/|$)|%2e|%2f|%5c|\\/i
const INTERNAL_SUFFIXES = [
  'localhost',
  'local',
  'internal',
  'localdomain',
  'home.arpa',
  'svc',
  'cluster.local',
  'in-addr.arpa',
  'ip6.arpa',
]

/**
 * A dotted-quad IPv4 address outside the loopback, private, link-local, CGNAT, documentation,
 * benchmark and reserved ranges.
 */
const isPublicIpv4 = (host: string): boolean => {
  if (!DOTTED_QUAD.test(host)) return false
  const parts = host.split('.')
  // A leading zero is read as octal by some resolvers.
  if (parts.some(part => part.length > 1 && part.startsWith('0'))) return false
  const [a, b, c, d] = parts.map(Number)
  if ([a, b, c, d].some(octet => octet > 255)) return false
  const isInternal =
    a === 0 ||
    a === 10 ||
    a === 127 ||
    (a === 100 && b >= 64 && b <= 127) ||
    (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 0 && (c === 0 || c === 2)) ||
    (a === 192 && b === 88 && c === 99) ||
    (a === 192 && b === 168) ||
    (a === 198 && (b === 18 || b === 19)) ||
    (a === 198 && b === 51 && c === 100) ||
    (a === 203 && b === 0 && c === 113) ||
    a >= 224
  return !isInternal
}

/**
 * Whether a notification allowlist entry follows the rules of the backend and of the NGSI-LD
 * guard plugin: scheme `https` or `http`, `*` only as a whole host label and not in the last two
 * labels, a port from 1 to 65535, no `..`, `.` segment, `%2e`, `%2f`, `%5c` or `\` in the path,
 * at most 2048 characters, and no loopback, private, reserved or local host (`localhost`,
 * `*.localhost`, `*.local`, `*.internal`, `*.localdomain`, `*.home.arpa`, `*.svc`,
 * `*.cluster.local`, single-label names, internal IPv4 literals, other numeric hosts, IPv6 literals,
 * so also IPv4-mapped and SIIT addresses), and only printable ASCII. The shared test vectors are in
 * `apisix-plugins/ngsi-ld-guard/t/target-cases.json`.
 */
export const isValidNotificationAllowlistPattern = (pattern: string): boolean =>
  notificationAllowlistPatternProblem(pattern) === null

/** The reasons for an invalid allowlist entry, in the order of the backend checks. */
export type NotificationAllowlistProblem =
  | 'tooLong'
  | 'notAscii'
  | 'ipv6'
  | 'shape'
  | 'port'
  | 'pathTraversal'
  | 'invalidHost'
  | 'wildcardLabel'
  | 'internalHost'
  | 'singleLabel'
  | 'wildcardDomain'
  | 'internalAddress'

/**
 * The reason why an allowlist entry is not valid, or `null` for a valid entry. Gives the same reason
 * as the backend (`NotificationAllowlistPattern.problemOf`), so the user sees the specific rule.
 */
export const notificationAllowlistPatternProblem = (pattern: string): NotificationAllowlistProblem | null => {
  if (pattern.length > MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH) return 'tooLong'
  if (NOT_PRINTABLE_ASCII.test(pattern)) return 'notAscii'
  if (/^https?:\/\/\[/.test(pattern)) return 'ipv6'
  const match = ALLOWLIST_PATTERN.exec(pattern)
  if (!match) return 'shape'
  const [, , rawHost, port, path] = match
  if (port !== undefined && (Number(port) < 1 || Number(port) > 65535)) return 'port'
  if (path !== undefined && PATH_TRAVERSAL.test(path)) return 'pathTraversal'
  const host = rawHost.toLowerCase()
  const labels = host.split('.')
  if (labels.some(label => label === '')) return 'invalidHost'
  if (labels.some(label => label.includes('*') && label !== '*')) return 'wildcardLabel'
  // The internal names first, so that "localhost" gets this reason and not the '*' reason.
  if (INTERNAL_SUFFIXES.some(suffix => host === suffix || host.endsWith(`.${suffix}`))) return 'internalHost'
  if (labels.length < 2 && !host.includes('*')) return 'singleLabel'
  if (labels.length < 2 || labels.slice(-2).some(label => label.includes('*'))) return 'wildcardDomain'
  if (NUMERIC_LABEL.test(labels[labels.length - 1]) && !isPublicIpv4(host)) return 'internalAddress'
  return null
}

/** Whether an allowlist has at most the allowed number of entries and only valid entries. */
export const isValidNotificationAllowlist = (allowlist: readonly string[]): boolean =>
  allowlist.length <= MAX_NOTIFICATION_ALLOWLIST_PATTERNS && allowlist.every(isValidNotificationAllowlistPattern)

const ALLOWLIST_PATTERN_ANY_CASE = new RegExp(ALLOWLIST_PATTERN.source, 'i')

/**
 * The form of an allowlist entry for the duplicate check: scheme and host in lower case, because
 * their case has no meaning in a URL. The port and the path keep their case. The check uses the
 * same pattern as the validation (without case), so it does not need the `URL` parser, which does
 * not accept '*' in a host. An entry that does not match the pattern stays as it is.
 */
const allowlistPatternKey = (pattern: string): string => {
  const match = ALLOWLIST_PATTERN_ANY_CASE.exec(pattern)
  if (!match) return pattern
  const [, scheme, host, port, path] = match
  const portPart = port === undefined ? '' : `:${port}`
  return `${scheme.toLowerCase()}://${host.toLowerCase()}${portPart}${path ?? ''}`
}

/** Whether the allowlist has this entry already. Scheme and host are compared without case. */
export const hasNotificationAllowlistPattern = (allowlist: readonly string[], pattern: string): boolean => {
  const key = allowlistPatternKey(pattern)
  return allowlist.some(entry => allowlistPatternKey(entry) === key)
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
