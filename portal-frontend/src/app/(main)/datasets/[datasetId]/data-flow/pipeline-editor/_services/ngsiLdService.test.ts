import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import type { PipelineNode } from '../_types/pipeline'
import type { PipelineSession } from '../_types/session'
import {
  isNgsiLdNodeConfigured,
  isValidNgsiLdEntityType,
  isValidNotificationAllowlist,
  isValidNotificationAllowlistPattern,
  MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH,
  MAX_NOTIFICATION_ALLOWLIST_PATTERNS,
  ngsiLdEntityTypeOwnerOutsideNode,
  ngsiLdEntityTypeOwnersOutsideSession,
  notificationAllowlistPatternProblem,
  toNgsiLdEntityType,
} from './ngsiLdService'
import { createEmptyPipeline } from './pipelineService'

const URN = 'urn:core:platform:civitas:datastructure:common:40d62719-abbf-8678-b20d-76f1ab99a2eb:1.0.0'

const ngsiLdNode = (nodeId: string, ngsiLdEntityType: string): PipelineNode =>
  ({
    id: nodeId,
    type: 'ngsiLd',
    position: { x: 0, y: 0 },
    data: {
      label: nodeId,
      configured: true,
      entityType: 'ngsiLd',
      ngsiLdEntityType,
      notificationAllowlist: [],
      dataStructureVersionId: 'ds-1/v-1',
      dataStructureUrn: URN,
    },
  }) as unknown as PipelineNode

const session = (sessionId: string, pipelineName: string, nodes: PipelineNode[]): PipelineSession => ({
  id: sessionId,
  name: pipelineName,
  pipeline: { ...createEmptyPipeline(pipelineName), nodes },
  isDirty: false,
  created: new Date(),
  lastModified: new Date(),
})

describe('isValidNgsiLdEntityType', () => {
  it('accepts a letter followed by up to 62 letters, digits and underscores', () => {
    expect(isValidNgsiLdEntityType('WeatherObserved')).toBe(true)
    expect(isValidNgsiLdEntityType('a')).toBe(true)
    expect(isValidNgsiLdEntityType(`A${'b_1'.repeat(20)}xy`)).toBe(true)
  })

  it('rejects empty, leading digit/underscore, other characters and too long values', () => {
    expect(isValidNgsiLdEntityType('')).toBe(false)
    expect(isValidNgsiLdEntityType('1Weather')).toBe(false)
    expect(isValidNgsiLdEntityType('_Weather')).toBe(false)
    expect(isValidNgsiLdEntityType('Weather Observed')).toBe(false)
    expect(isValidNgsiLdEntityType('Weather-Observed')).toBe(false)
    expect(isValidNgsiLdEntityType(`A${'b'.repeat(63)}`)).toBe(false)
  })
})

describe('toNgsiLdEntityType', () => {
  it('builds a valid PascalCase type from a data structure name', () => {
    expect(toNgsiLdEntityType('weather observed')).toBe('WeatherObserved')
    expect(toNgsiLdEntityType('Parking-Spot (v2)')).toBe('ParkingSpotV2')
    expect(toNgsiLdEntityType('2nd sensor')).toBe('ndSensor')
  })

  it('returns an empty string when no allowed character is left', () => {
    expect(toNgsiLdEntityType('äöü')).toBe('')
  })
})

describe('isValidNotificationAllowlistPattern', () => {
  it('accepts https URLs with a wildcard in the host', () => {
    expect(isValidNotificationAllowlistPattern('https://*.stadt-x.de/')).toBe(true)
    expect(isValidNotificationAllowlistPattern('https://partner.example.org/hook')).toBe(true)
    expect(isValidNotificationAllowlistPattern('https://partner.example.org:8443')).toBe(true)
  })

  it('accepts an explicit http entry and a public IPv4 address', () => {
    expect(isValidNotificationAllowlistPattern('http://example.org/')).toBe(true)
    expect(isValidNotificationAllowlistPattern('https://8.8.8.8/hook')).toBe(true)
    expect(isValidNotificationAllowlistPattern('http://*/')).toBe(false)
  })

  it('rejects loopback, private and cluster-internal hosts', () => {
    for (const pattern of [
      'http://localhost:3000/hook',
      'https://localhost/',
      'http://*.localhost/',
      'https://app.localhost/',
      'http://portal-backend.civitas.svc/',
      'https://*.civitas.svc.cluster.local/',
      'https://intranet/',
      'http://127.0.0.1:8080/',
      'https://10.0.0.5/',
      'https://172.16.4.1/',
      'https://192.168.1.10/',
      'https://169.254.169.254/latest',
      'https://100.64.0.1/',
      'https://0.0.0.0/',
      'https://0x7f.1/',
      'https://127.1/',
      'https://010.0.0.1/',
      'https://[::1]/',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(false)
    }
  })

  it('rejects a wildcard outside the host, other schemes and malformed values', () => {
    expect(isValidNotificationAllowlistPattern('https://example.org/*')).toBe(false)
    expect(isValidNotificationAllowlistPattern('ftp://example.org/')).toBe(false)
    expect(isValidNotificationAllowlistPattern('example.org')).toBe(false)
    expect(isValidNotificationAllowlistPattern('')).toBe(false)
    expect(isValidNotificationAllowlistPattern('https://exa mple.org/')).toBe(false)
    expect(isValidNotificationAllowlistPattern('https://*.de/')).toBe(false)
    expect(isValidNotificationAllowlistPattern('https://example.org/hook?token=1')).toBe(false)
  })

  it('accepts "*" as whole host labels, ports from 1 to 65535 and dots inside path segments', () => {
    for (const pattern of [
      'https://*.partner.example.org:8443/notify/v1',
      'https://api.*.partner.example.org/',
      'https://partner.example.org:1/',
      'https://partner.example.org:65535/',
      'https://partner.example.org/a.b/c.json',
      'https://192.0.3.1/',
      'https://198.20.0.1/',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(true)
    }
  })

  it('rejects "*" inside a label, ports outside 1 to 65535 and traversal in the path', () => {
    for (const pattern of [
      'https://*allowed.example.com/',
      'https://api-*.partner.example.org/',
      'https://partner.example.org:0/',
      'https://partner.example.org:99999/',
      'https://partner.example.org:65536/',
      'https://partner.example.org/../admin',
      'https://partner.example.org/a/..',
      'https://partner.example.org/./a',
      'https://partner.example.org/%2e%2e/admin',
      'https://partner.example.org/%2E/admin',
      'https://partner.example.org/a%2fb',
      'https://partner.example.org/a\\b',
      'https://partner.example.org/a%5cb',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(false)
    }
  })

  it('rejects local names and documentation, benchmark and reserved ranges', () => {
    for (const pattern of [
      'https://printer.local/',
      'https://*.local/',
      'https://db.internal/',
      'https://*.corp.internal/',
      'https://nas.localdomain/',
      'https://router.home.arpa/',
      'https://*.home.arpa/',
      'https://1.0.0.127.in-addr.arpa/',
      'https://192.0.0.1/',
      'https://192.0.2.10/',
      'https://192.88.99.1/',
      'https://198.18.0.1/',
      'https://198.19.255.1/',
      'https://198.51.100.7/',
      'https://203.0.113.9/',
      'https://240.0.0.1/',
      'https://255.255.255.255/',
      'https://[2001:db8::1]/',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(false)
    }
  })

  it('rejects non-ASCII characters and whitespace like the backend (G-10)', () => {
    for (const pattern of [
      'https://partner.example.org/a\u00a0b',
      'https://partner.example.org/\u00fc',
      'https://partner.example.org/a\tb',
      'https://b\u00fccher.de/',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(false)
    }
  })

  it('rejects every IPv6 literal, also IPv4-mapped and SIIT addresses (G-9)', () => {
    for (const pattern of [
      'https://[::ffff:0:7f00:1]/',
      'https://[::ffff:0:127.0.0.1]/',
      'https://[::ffff:127.0.0.1]/',
      'https://[2001:4860:4860::8888]/',
    ]) {
      expect(isValidNotificationAllowlistPattern(pattern), pattern).toBe(false)
    }
  })

  it('rejects a pattern longer than the backend limit', () => {
    const prefix = 'https://example.org/'
    const atLimit = prefix + 'a'.repeat(MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH - prefix.length)
    expect(isValidNotificationAllowlistPattern(atLimit)).toBe(true)
    expect(isValidNotificationAllowlistPattern(`${atLimit}a`)).toBe(false)
  })
})

describe('notificationAllowlistPatternProblem', () => {
  it('gives no problem for a valid pattern', () => {
    expect(notificationAllowlistPatternProblem('https://*.example.org/hook')).toBeNull()
  })

  // The same reasons as NotificationAllowlistPattern.problemOf in the backend (G-10, H-10).
  it.each([
    ['https://exa mple.org/', 'notAscii'],
    ['https://exämple.org/', 'notAscii'],
    ['https://[::1]/', 'ipv6'],
    ['ftp://example.org/', 'shape'],
    ['https://example.org/hook?token=1', 'shape'],
    ['https://example.org:70000/', 'port'],
    ['https://example.org/a/../b', 'pathTraversal'],
    ['https://example..org/', 'invalidHost'],
    ['https://ab*.example.org/', 'wildcardLabel'],
    ['http://localhost/', 'internalHost'],
    ['https://api.svc.cluster.local/', 'internalHost'],
    ['https://intranet/', 'singleLabel'],
    ['https://*.de/', 'wildcardDomain'],
    ['http://127.0.0.1/', 'internalAddress'],
    ['http://192.168.1.10/', 'internalAddress'],
  ])('%s → %s', (pattern, problem) => {
    expect(notificationAllowlistPatternProblem(pattern)).toBe(problem)
  })

  it('gives tooLong for a pattern over the backend limit', () => {
    const pattern = `https://example.org/${'a'.repeat(MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH)}`
    expect(notificationAllowlistPatternProblem(pattern)).toBe('tooLong')
  })
})

interface SharedEntryCase {
  entry: string
  valid: boolean
  portalValid?: boolean
}

// The test vectors the NGSI-LD guard plugin and the backend share (G-14). `portalValid` marks a case where
// the portal is stricter than the plugin on purpose; otherwise `valid` applies.
const sharedEntryCases: SharedEntryCase[] = JSON.parse(
  readFileSync(resolve(process.cwd(), '../apisix-plugins/ngsi-ld-guard/t/target-cases.json'), 'utf-8'),
).entries

describe('isValidNotificationAllowlistPattern with the shared plugin test vectors', () => {
  it('has test vectors', () => {
    expect(sharedEntryCases.length).toBeGreaterThan(0)
  })

  it.each(sharedEntryCases)('$entry', ({ entry, valid, portalValid }) => {
    expect(isValidNotificationAllowlistPattern(entry)).toBe(portalValid ?? valid)
  })
})

describe('isValidNotificationAllowlist', () => {
  const patterns = (count: number) => Array.from({ length: count }, (_, i) => `https://p${i}.example.org/`)

  it('accepts up to the backend limit of patterns and rejects more', () => {
    expect(isValidNotificationAllowlist(patterns(MAX_NOTIFICATION_ALLOWLIST_PATTERNS))).toBe(true)
    expect(isValidNotificationAllowlist(patterns(MAX_NOTIFICATION_ALLOWLIST_PATTERNS + 1))).toBe(false)
  })
})

describe('isNgsiLdNodeConfigured', () => {
  const configured = { dataStructureVersionId: 'ds-1/v-1', ngsiLdEntityType: 'Weather', notificationAllowlist: [] }

  it('needs a data structure, a valid entity type and valid allowlist entries', () => {
    expect(isNgsiLdNodeConfigured(configured)).toBe(true)
    expect(isNgsiLdNodeConfigured({ ...configured, dataStructureVersionId: undefined })).toBe(false)
    expect(isNgsiLdNodeConfigured({ ...configured, ngsiLdEntityType: '' })).toBe(false)
    expect(isNgsiLdNodeConfigured({ ...configured, notificationAllowlist: ['http://localhost/'] })).toBe(false)
    const tooMany = Array.from({ length: 101 }, (_, i) => `https://p${i}.example.org/`)
    expect(isNgsiLdNodeConfigured({ ...configured, notificationAllowlist: tooMany })).toBe(false)
  })
})

describe('NGSI-LD entity types across the pipelines of a dataset', () => {
  const sessions = [
    session('s-1', 'Weather', [ngsiLdNode('ngsi-1', 'WeatherObserved')]),
    session('s-2', 'Parking', [ngsiLdNode('ngsi-2', 'ParkingSpot'), ngsiLdNode('ngsi-3', '')]),
  ]

  it('names the pipelines that use each entity type outside the given pipeline', () => {
    expect(ngsiLdEntityTypeOwnersOutsideSession(sessions, 's-1')).toEqual({ ParkingSpot: 'Parking' })
  })

  it('finds the pipeline of another node with the same entity type', () => {
    expect(ngsiLdEntityTypeOwnerOutsideNode(sessions, 'ngsi-9', 'WeatherObserved')).toBe('Weather')
    expect(ngsiLdEntityTypeOwnerOutsideNode(sessions, 'ngsi-1', 'WeatherObserved')).toBeNull()
    expect(ngsiLdEntityTypeOwnerOutsideNode(sessions, 'ngsi-9', '')).toBeNull()
  })
})
