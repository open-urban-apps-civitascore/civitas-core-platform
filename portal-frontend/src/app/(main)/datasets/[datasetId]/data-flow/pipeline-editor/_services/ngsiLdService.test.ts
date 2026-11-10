import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import type { NgsiLdNodeData } from '../_types/nodes'
import type { PipelineNode } from '../_types/pipeline'
import type { PipelineSession } from '../_types/session'
import {
  conflictingNgsiLdUsage,
  hasNotificationAllowlistPattern,
  isNgsiLdCoreTerm,
  isNgsiLdNodeConfigured,
  isSameDataStructureVersion,
  isValidNgsiLdEntityType,
  isValidNotificationAllowlist,
  isValidNotificationAllowlistPattern,
  MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH,
  MAX_NOTIFICATION_ALLOWLIST_PATTERNS,
  ngsiLdEntityTypeUsagesOutsideSession,
  ngsiLdEntityTypeVersionConflictOutsideNode,
  ngsiLdStorageConfigurationUrn,
  ngsiLdStorageFields,
  notificationAllowlistPatternProblem,
  pipelinesSharingNgsiLdStorage,
  sharableNgsiLdStorage,
  toNgsiLdEntityType,
  withSharedNgsiLdStorage,
} from './ngsiLdService'
import { createEmptyPipeline } from './pipelineService'

const URN = 'urn:core:platform:civitas:datastructure:common:40d62719-abbf-8678-b20d-76f1ab99a2eb:1.0.0'

const ngsiLdNode = (nodeId: string, ngsiLdEntityType: string, entityId?: string): PipelineNode =>
  ({
    id: nodeId,
    type: 'ngsiLd',
    position: { x: 0, y: 0 },
    data: {
      label: nodeId,
      configured: true,
      entityType: 'ngsiLd',
      ngsiLdEntityType,
      dataStructureVersionId: 'ds-1/v-1',
      dataStructureUrn: URN,
      ...(entityId ? { entityId, configurationUrn: `urn:sink:${entityId}:1.0.0` } : {}),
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

describe('isNgsiLdCoreTerm', () => {
  it('finds the terms of the NGSI-LD core context, with case', () => {
    expect(isNgsiLdCoreTerm('Feature')).toBe(true)
    expect(isNgsiLdCoreTerm('Property')).toBe(true)
    expect(isNgsiLdCoreTerm('Subscription')).toBe(true)
    expect(isNgsiLdCoreTerm('feature')).toBe(false)
    expect(isNgsiLdCoreTerm('WeatherObserved')).toBe(false)
  })

  it('has the terms of the backend list', () => {
    const backendTerms = readFileSync(
      resolve(
        process.cwd(),
        '../config-adapter/config-adapter-api/src/main/resources/de/civitascore/configadapter/model/dataset/ngsi-ld-core-terms-v1.9.txt',
      ),
      'utf-8',
    )
      .split('\n')
      .map(line => line.trim())
      .filter(line => line !== '' && !line.startsWith('#'))
    expect(backendTerms.length).toBeGreaterThan(0)
    expect(backendTerms.filter(term => !isNgsiLdCoreTerm(term))).toEqual([])
  })

  it('makes a core term an invalid entity type', () => {
    expect(isValidNgsiLdEntityType('Feature')).toBe(false)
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

describe('hasNotificationAllowlistPattern', () => {
  const allowlist = ['https://*.Example.org/Path']

  it('finds an entry that differs only in the case of the scheme or the host (R-32)', () => {
    expect(hasNotificationAllowlistPattern(allowlist, 'https://*.Example.org/Path')).toBe(true)
    expect(hasNotificationAllowlistPattern(allowlist, 'HTTPS://*.EXAMPLE.ORG/Path')).toBe(true)
  })

  it('keeps the case of the path, the port and an entry that is not valid', () => {
    expect(hasNotificationAllowlistPattern(allowlist, 'https://*.example.org/path')).toBe(false)
    expect(hasNotificationAllowlistPattern(allowlist, 'https://*.example.org:8443/Path')).toBe(false)
    expect(hasNotificationAllowlistPattern(['ftp://A.org/'], 'ftp://a.org/')).toBe(false)
    expect(hasNotificationAllowlistPattern(['ftp://A.org/'], 'ftp://A.org/')).toBe(true)
  })
})

describe('isNgsiLdNodeConfigured', () => {
  const configured = { dataStructureVersionId: 'ds-1/v-1', ngsiLdEntityType: 'Weather' }

  it('needs a data structure and a valid entity type', () => {
    expect(isNgsiLdNodeConfigured(configured)).toBe(true)
    expect(isNgsiLdNodeConfigured({ ...configured, dataStructureVersionId: undefined })).toBe(false)
    expect(isNgsiLdNodeConfigured({ ...configured, ngsiLdEntityType: '' })).toBe(false)
  })
})

describe('NGSI-LD entity types across the pipelines of a dataset (D5, D6)', () => {
  const sessions = [
    session('s-1', 'Weather', [ngsiLdNode('ngsi-1', 'WeatherObserved')]),
    session('s-2', 'Parking', [ngsiLdNode('ngsi-2', 'ParkingSpot'), ngsiLdNode('ngsi-3', '')]),
  ]
  const SAME_VERSION = { dataStructureVersionId: 'ds-1/v-1', dataStructureUrn: URN }
  const OTHER_VERSION = { dataStructureVersionId: 'ds-1/v-2', dataStructureUrn: URN.replace('1.0.0', '2.0.0') }

  it('names the pipelines and the data structure versions of each entity type outside the given pipeline', () => {
    expect(ngsiLdEntityTypeUsagesOutsideSession(sessions, 's-1')).toEqual({
      ParkingSpot: [{ pipelineName: 'Parking', dataSinkId: undefined, ...SAME_VERSION }],
    })
  })

  it('allows another node with the same entity type and the same data structure version', () => {
    expect(ngsiLdEntityTypeVersionConflictOutsideNode(sessions, 'ngsi-9', 'WeatherObserved', SAME_VERSION)).toBeNull()
  })

  it('names the pipeline of another node with the same entity type and another data structure version', () => {
    expect(ngsiLdEntityTypeVersionConflictOutsideNode(sessions, 'ngsi-9', 'WeatherObserved', OTHER_VERSION)).toBe(
      'Weather',
    )
    expect(ngsiLdEntityTypeVersionConflictOutsideNode(sessions, 'ngsi-1', 'WeatherObserved', OTHER_VERSION)).toBeNull()
    expect(ngsiLdEntityTypeVersionConflictOutsideNode(sessions, 'ngsi-9', '', OTHER_VERSION)).toBeNull()
  })

  it('compares the versioned URN first and the composite key only when a URN is missing', () => {
    expect(isSameDataStructureVersion(SAME_VERSION, { ...SAME_VERSION, dataStructureVersionId: 'other' })).toBe(true)
    expect(isSameDataStructureVersion(SAME_VERSION, { ...SAME_VERSION, dataStructureUrn: 'urn:other' })).toBe(false)
    expect(isSameDataStructureVersion({ dataStructureVersionId: 'ds-1/v-1' }, SAME_VERSION)).toBe(true)
    expect(isSameDataStructureVersion({ dataStructureVersionId: 'ds-1/v-2' }, SAME_VERSION)).toBe(false)
  })

  it('finds no conflict while a node has no data structure version', () => {
    expect(isSameDataStructureVersion({}, OTHER_VERSION)).toBe(true)
    expect(ngsiLdEntityTypeVersionConflictOutsideNode(sessions, 'ngsi-9', 'WeatherObserved', {})).toBeNull()
  })

  it('finds the first use with another data structure version', () => {
    const usages = [
      { pipelineName: 'A', ...SAME_VERSION },
      { pipelineName: 'B', ...OTHER_VERSION },
    ]
    expect(conflictingNgsiLdUsage(usages, SAME_VERSION)?.pipelineName).toBe('B')
    expect(conflictingNgsiLdUsage(usages.slice(0, 1), SAME_VERSION)).toBeNull()
    expect(conflictingNgsiLdUsage(undefined, SAME_VERSION)).toBeNull()
  })
})

describe('several pipelines writing into one NGSI-LD Data storage (E10)', () => {
  const sessions = [
    session('s-1', 'Stammdaten', [ngsiLdNode('ngsi-1', 'WeatherObserved', 'sink-1')]),
    session('s-2', 'Messwerte', [ngsiLdNode('ngsi-2', 'WeatherObserved', 'sink-1')]),
    session('s-3', 'Neu', [ngsiLdNode('ngsi-3', 'WeatherObserved')]),
  ]
  const dataOf = (node: PipelineNode) => node.data as NgsiLdNodeData

  it('offers the saved Data storage of another pipeline to a new node with the same entity type', () => {
    const newNode = sessions[2].pipeline.nodes[0]
    const sharable = sharableNgsiLdStorage(sessions, 's-3', { id: newNode.id, data: dataOf(newNode) })
    expect(sharable?.pipelineName).toBe('Stammdaten')
    expect(sharable?.fields.entityId).toBe('sink-1')
    expect(sharable?.fields.configurationUrn).toBe('urn:sink:sink-1:1.0.0')
  })

  it('offers nothing to a node that has its own saved Data storage', () => {
    const savedNode = sessions[1].pipeline.nodes[0]
    expect(sharableNgsiLdStorage(sessions, 's-2', { id: savedNode.id, data: dataOf(savedNode) })).toBeNull()
  })

  it('gives the configurationUrn of the Data storage from the pipelines that write into it (R-16)', () => {
    const pipelines = sessions.map(candidate => candidate.pipeline)
    expect(ngsiLdStorageConfigurationUrn(pipelines, 'sink-1')).toBe('urn:sink:sink-1:1.0.0')
    expect(ngsiLdStorageConfigurationUrn(pipelines, 'sink-2')).toBeUndefined()
  })

  it('names the other pipelines that write into the Data storage', () => {
    expect(pipelinesSharingNgsiLdStorage(sessions, 's-1', 'sink-1')).toEqual(['Messwerte'])
    expect(pipelinesSharingNgsiLdStorage(sessions, 's-1', undefined)).toEqual([])
  })

  it('applies a change of the Data storage to the nodes of another pipeline that write into it', () => {
    const changed = { ...dataOf(sessions[0].pipeline.nodes[0]), dataStructureUrn: `${URN}-changed` }
    const otherPipeline = sessions[1].pipeline
    const updated = withSharedNgsiLdStorage(otherPipeline, ngsiLdStorageFields(changed))
    expect(dataOf(updated.nodes[0]).dataStructureUrn).toBe(`${URN}-changed`)
    expect(withSharedNgsiLdStorage(updated, ngsiLdStorageFields(changed))).toBe(updated)
    expect(withSharedNgsiLdStorage(sessions[2].pipeline, ngsiLdStorageFields(changed))).toBe(sessions[2].pipeline)
  })
})
