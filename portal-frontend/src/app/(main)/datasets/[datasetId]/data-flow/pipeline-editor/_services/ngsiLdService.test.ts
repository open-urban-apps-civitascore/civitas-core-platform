import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import type { PipelineNode } from '../_types/pipeline'
import type { PipelineSession } from '../_types/session'
import {
  conflictingNgsiLdUsage,
  isNgsiLdCoreTerm,
  isNgsiLdNodeConfigured,
  isSameDataStructureVersion,
  isValidNgsiLdEntityType,
  ngsiLdEntityTypeUsagesOutsideSession,
  ngsiLdEntityTypeVersionConflictOutsideNode,
  toNgsiLdEntityType,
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
      ParkingSpot: [{ pipelineName: 'Parking', ...SAME_VERSION }],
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
