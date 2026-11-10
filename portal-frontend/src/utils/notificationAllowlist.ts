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

const MIN_PORT = 1
const MAX_PORT = 65535

// An IPv4 address outside all internal and reserved ranges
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

// Same rules as the backend and the NGSI-LD guard plugin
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

// The reason an entry is not valid, or null. Same reasons as the backend
export const notificationAllowlistPatternProblem = (pattern: string): NotificationAllowlistProblem | null => {
  if (pattern.length > MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH) return 'tooLong'
  if (NOT_PRINTABLE_ASCII.test(pattern)) return 'notAscii'
  if (/^https?:\/\/\[/.test(pattern)) return 'ipv6'
  const match = ALLOWLIST_PATTERN.exec(pattern)
  if (!match) return 'shape'
  const [, , rawHost, port, path] = match
  if (port !== undefined && (Number(port) < MIN_PORT || Number(port) > MAX_PORT)) return 'port'
  if (path !== undefined && PATH_TRAVERSAL.test(path)) return 'pathTraversal'
  const host = rawHost.toLowerCase()
  const labels = host.split('.')
  if (labels.some(label => label === '')) return 'invalidHost'
  if (labels.some(label => label.includes('*') && label !== '*')) return 'wildcardLabel'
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

// Scheme and host in lower case; port and path keep their case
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
