import { isNgsiLdNodeData, type NgsiLdNodeData } from '../_types/nodes'
import type { PipelineSession } from '../_types/session'

/** Mirrors the `entityType` pattern of the NGSI_LD sink schema. */
const NGSI_LD_ENTITY_TYPE_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,62}$/
export const MAX_NGSI_LD_ENTITY_TYPE_LENGTH = 63

export const isValidNgsiLdEntityType = (entityType: string): boolean => NGSI_LD_ENTITY_TYPE_PATTERN.test(entityType)

/**
 * Default entity type for a data structure name: the name in PascalCase, without characters the
 * pattern does not allow and without leading digits/underscores. Empty when nothing is left.
 */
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

/** Entity type → name of the pipeline using it. */
export type NgsiLdEntityTypeOwners = Readonly<Record<string, string>>

interface NgsiLdUsage {
  entityType: string
  pipelineName: string
  sessionId: string
  nodeId: string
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
            },
          ]
        : [],
    ),
  )

const entityTypeOwners = (
  sessions: readonly PipelineSession[],
  isOwnUsage: (usage: NgsiLdUsage) => boolean,
): NgsiLdEntityTypeOwners => {
  const owners: Record<string, string> = {}
  for (const usage of ngsiLdUsages(sessions)) {
    if (isOwnUsage(usage) || owners[usage.entityType]) continue
    owners[usage.entityType] = usage.pipelineName
  }
  return owners
}

/** The pipelines using each NGSI-LD entity type outside the given pipeline. */
export const ngsiLdEntityTypeOwnersOutsideSession = (
  sessions: readonly PipelineSession[],
  sessionId: string | null,
): NgsiLdEntityTypeOwners => entityTypeOwners(sessions, usage => usage.sessionId === sessionId)

/** The pipeline using this entity type in any other NGSI-LD storage node, or null. */
export const ngsiLdEntityTypeOwnerOutsideNode = (
  sessions: readonly PipelineSession[],
  nodeId: string,
  entityType: string,
): string | null => {
  if (entityType === '') return null
  return entityTypeOwners(sessions, usage => usage.nodeId === nodeId)[entityType] ?? null
}

/** An NGSI-LD storage node is configured with a data structure, a valid entity type and valid allowlist entries. */
export const isNgsiLdNodeConfigured = (
  data: Pick<NgsiLdNodeData, 'dataStructureVersionId' | 'ngsiLdEntityType' | 'notificationAllowlist'>,
): boolean =>
  !!data.dataStructureVersionId &&
  isValidNgsiLdEntityType(data.ngsiLdEntityType) &&
  isValidNotificationAllowlist(data.notificationAllowlist ?? [])
