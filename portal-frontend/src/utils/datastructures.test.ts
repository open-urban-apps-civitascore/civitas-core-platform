import { afterEach, assert, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { exportToJsonSchema } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import { buildDatastructureModelPayload } from '@/components/datastructure-editor/services/modelUploadService'
import type { DatastructureDiagram } from '@/components/datastructure-editor/types/diagram'
import { DataStructureDraftSchema } from '@/generated/core'
import {
  cls,
  datastructureFixtures,
  diagram,
  enm,
  inlinedRootModel,
  rel,
  servedModel,
} from '@/test-support/datastructureFixtures'
import type {
  Datastructure,
  DatastructuresListData,
  DatastructureVersion,
  DatastructureVersionFormData,
  DatastructureVersionSummary,
} from '@/types/datastructures'
import { DATASTRUCTURE_STATUS_TYPES } from '@/types/datastructures'
import { logicalUrnOf } from '@/utils/coreUrn'

import {
  buildSessionFromVersion,
  buildValidatedVersionModel,
  duplicationErrorMessage,
  expectedVersionNumbers,
  getDatastructureFieldOptions,
  getDatastructureVersionHref,
  highestNumberedVersion,
  mapDatastructureApiToListData,
  mapDatastructuresApiToListData,
  mapDatastructureVersionFormToApiData,
  nextVersionNumber,
  parseDatastructureVersionFormData,
  sortVersionsDesc,
  versionCreationErrorMessage,
  versionLabel,
  versionStatusChangeErrorMessage,
} from './datastructures'

type Version = Datastructure['dataStructureVersions'][number]

const createVersion = (versionNumber: string, dataStructureId = 'ds1'): Version => ({
  id: versionNumber,
  version: versionNumber,
  description: `Test Description ${versionNumber}`,
  dataStructureVersionStatus: 'DRAFT',
  dataStructureId,
  createdAt: new Date().toISOString(),
  modifiedAt: new Date().toISOString(),
})

const createDatastructure = (versions: string[], datastructureId = 'ds1'): Datastructure => ({
  id: datastructureId,
  name: `Datastructure ${datastructureId}`,
  description: 'Datastructure Description',
  type: 'CUSTOM',
  inUse: false,
  dataStructureVersions: versions.map(version => createVersion(version, datastructureId)),
  assignments: [],
  createdAt: new Date().toISOString(),
  modifiedAt: new Date().toISOString(),
})

const createVersionSummary = (overrides?: Partial<DatastructureVersionSummary>): DatastructureVersionSummary => ({
  id: 'v1',
  version: '1.0',
  description: 'Version Description',
  dataStructureVersionStatus: 'DRAFT',
  dataStructureId: 'ds1',
  createdAt: new Date().toISOString(),
  modifiedAt: new Date().toISOString(),
  ...overrides,
})

const createVersionDetail = (overrides?: Partial<DatastructureVersion>): DatastructureVersion => ({
  id: 'version-id',
  version: '1.0',
  description: 'Version Description',
  dataStructureVersionStatus: 'DRAFT',
  modelName: 'Test Model',
  model: { $id: 'http://civitas.org/model/test', type: 'object', properties: {} },
  styles: null,
  dataStructure: {
    id: 'ds-id',
    name: 'Datastructure',
    type: 'CUSTOM',
  },
  createdAt: new Date().toISOString(),
  modifiedAt: new Date().toISOString(),
  ...overrides,
})

const emptyDiagram = (): DatastructureDiagram => ({
  id: 'diagram-id',
  name: 'Diagram Name',
  nodes: [],
  edges: [],
  lastModified: new Date(),
  isDirty: false,
})

const modelOfTwoClasses = {
  title: 'Struct',
  $ref: '#/$defs/Alpha',
  $defs: {
    Alpha: { type: 'object', title: 'Alpha', properties: { part: { $ref: '#/$defs/Beta' } } },
    Beta: { type: 'object', title: 'Beta', properties: { name: { type: 'string' } } },
  },
}

const createVersionFormData = (overrides?: Partial<DatastructureVersionFormData>): DatastructureVersionFormData => ({
  id: 'version-id',
  version: '1.0.0',
  description: 'Version Description',
  dataStructureVersionStatus: 'DRAFT',
  modelName: 'Test Model',
  nodes: [],
  edges: [],
  ...overrides,
})

describe('mapDatastructureApiToListData', () => {
  it('maps one data structure with the highest version number and its versions in descending order', () => {
    const datastructure = createDatastructure(['1.0.0', '2.0.0', '1.1.0'])

    const result = mapDatastructureApiToListData(datastructure)

    expect(result).toMatchObject({ id: 'ds1', name: 'Datastructure ds1', type: 'CUSTOM', versionNumber: '2.0.0' })
    expect(result.versions.map(version => version.versionNumber)).toEqual(['2.0.0', '1.1.0', '1.0.0'])
  })
})

describe('mapDatastructuresApiToListData', () => {
  it('maps basic fields correctly', () => {
    const datastructure: Datastructure = createDatastructure(['1.0'])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result).toHaveLength(1)
    expect(result[0]).toMatchObject({
      id: datastructure.id,
      dataStructureId: datastructure.id,
      name: datastructure.name,
      description: datastructure.description,
      status: null,
      type: 'CUSTOM',
      origin: null,
      versionNumber: '1.0',
      inUse: datastructure.inUse,
    })
  })

  it('maps versions correctly', () => {
    const datastructure: Datastructure = createDatastructure(['1.0'])

    const { dataStructureVersions } = datastructure
    const expectedVersions = [{ ...dataStructureVersions[0], name: `Version ${dataStructureVersions[0].version}` }]
    const expectedResult: DatastructuresListData = {
      id: datastructure.id,
      name: datastructure.name,
      description: datastructure.description as string,
      type: 'CUSTOM',
      origin: null,
      status: null,
      versionNumber: expectedVersions[0].version,
      versionCountByStatus: { AVAILABLE: 0, DRAFT: 1 },
      inUseByReleasedVersionCount: 0,
      versions: [
        {
          id: expectedVersions[0].id,
          name: `Version ${expectedVersions[0].version}`,
          description: expectedVersions[0].description as string,
          type: null,
          origin: null,
          status: expectedVersions[0].dataStructureVersionStatus,
          versionNumber: expectedVersions[0].version,
          versions: [],
        },
      ],
    }

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result).toHaveLength(1)
    expect(result[0]).toMatchObject(expectedResult)
  })

  it('carries the released-referrer flag onto the structure row and each version row', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0'])
    datastructure.inUseByReleased = true
    datastructure.dataStructureVersions[0].inUseByReleased = true

    const result = mapDatastructuresApiToListData([datastructure])
    const byVersion = Object.fromEntries(result[0].versions.map(version => [version.versionNumber, version]))

    expect(result[0].inUseByReleased).toBe(true)
    expect(byVersion['1.0'].inUseByReleased).toBe(true)
    expect(byVersion['2.0'].inUseByReleased).toBeUndefined()
  })

  it('carries the in-use flag onto each version row, which decides whether its delete asks for confirmation', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0'])
    datastructure.dataStructureVersions[0].inUse = true
    datastructure.dataStructureVersions[1].inUse = false

    const result = mapDatastructuresApiToListData([datastructure])
    const byVersion = Object.fromEntries(result[0].versions.map(version => [version.versionNumber, version]))

    expect(byVersion['1.0'].inUse).toBe(true)
    expect(byVersion['2.0'].inUse).toBe(false)
  })

  it('counts the versions of each status on the structure row', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0', '3.0'])
    datastructure.dataStructureVersions[0].dataStructureVersionStatus = DATASTRUCTURE_STATUS_TYPES.AVAILABLE
    datastructure.dataStructureVersions[1].dataStructureVersionStatus = DATASTRUCTURE_STATUS_TYPES.AVAILABLE

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versionCountByStatus).toEqual({ AVAILABLE: 2, DRAFT: 1 })
  })

  it('counts only the versions that a released entity uses', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0', '3.0'])
    datastructure.dataStructureVersions[0].inUse = true
    datastructure.dataStructureVersions[0].inUseByReleased = true
    datastructure.dataStructureVersions[1].inUse = true
    datastructure.dataStructureVersions[1].inUseByReleased = false

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].inUseByReleasedVersionCount).toBe(1)
  })

  it('sets zero counts on a structure without versions', () => {
    const datastructure: Datastructure = createDatastructure([])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versionCountByStatus).toEqual({ AVAILABLE: 0, DRAFT: 0 })
    expect(result[0].inUseByReleasedVersionCount).toBe(0)
  })

  it('sets no counts on the version rows', () => {
    const datastructure: Datastructure = createDatastructure(['1.0'])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versions[0].versionCountByStatus).toBeUndefined()
    expect(result[0].versions[0].inUseByReleasedVersionCount).toBeUndefined()
  })

  it('selects the highest numeric version', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '1.1', '2.0'])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versionNumber).toBe('2.0')
  })

  it('adds empty versions array to each version', () => {
    const datastructure: Datastructure = createDatastructure(['1.0'])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versions).toHaveLength(1)
    result[0].versions.forEach(version => {
      expect(version.versions).toEqual([])
    })
  })

  it('handles multiple datastructures', () => {
    const datastructures: Datastructure[] = [
      createDatastructure(['1.0', '1.1', '2.0'], 'ds1'),
      createDatastructure(['1.0', '1.1', '1.2'], 'ds2'),
    ]

    const result = mapDatastructuresApiToListData(datastructures)

    expect(result).toHaveLength(2)
    expect(result[0].id).toBe('ds1')
    expect(result[0].versionNumber).toBe('2.0')
    expect(result[1].id).toBe('ds2')
    expect(result[1].versionNumber).toBe('1.2')
  })

  it('returns null for versionNumber and source when versions array is empty', () => {
    const datastructure: Datastructure = createDatastructure([])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result).toHaveLength(1)
    expect(result[0].versionNumber).toBeNull()
    expect(result[0].versions).toEqual([])
  })

  it('sorts the versions subrows by version number, highest first', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0', '1.1'])

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versions.map(version => version.versionNumber)).toEqual(['2.0', '1.1', '1.0'])
  })

  it('puts a version subrow with no stored model on top of the numbered ones', () => {
    const datastructure: Datastructure = createDatastructure(['1.0', '2.0'])
    datastructure.dataStructureVersions.push(createVersionSummary({ id: 'draft', version: null }))

    const result = mapDatastructuresApiToListData([datastructure])

    expect(result[0].versions.map(version => version.id)).toEqual(['draft', '2.0', '1.0'])
  })
})

describe('a version with no stored model', () => {
  it('is skipped when picking the number a datastructure shows', () => {
    const structure = createDatastructure(['1.0.0'])
    structure.dataStructureVersions.push(createVersionSummary({ id: 'no-model', version: null }))

    const [row] = mapDatastructuresApiToListData([structure])

    expect(row.versionNumber).toBe('1.0.0')
  })
})

describe('sortVersionsDesc', () => {
  it('sorts by version number, highest first, regardless of input order', () => {
    const low = createVersionSummary({ id: 'v1', version: '1.0' })
    const high = createVersionSummary({ id: 'v3', version: '2.0' })
    const mid = createVersionSummary({ id: 'v2', version: '1.1' })

    const result = sortVersionsDesc([low, high, mid])

    expect(result.map(version => version.id)).toEqual(['v3', 'v2', 'v1'])
  })

  it('sorts numerically rather than lexicographically', () => {
    const v2 = createVersionSummary({ id: 'v2', version: '1.2.0' })
    const v10 = createVersionSummary({ id: 'v10', version: '1.10.0' })

    const result = sortVersionsDesc([v2, v10])

    expect(result.map(version => version.id)).toEqual(['v10', 'v2'])
  })

  it('puts a version with no stored model on top, ahead of every numbered version', () => {
    const draft = createVersionSummary({ id: 'draft', version: null, createdAt: '2024-01-01T00:00:00.000Z' })
    const numbered = createVersionSummary({ id: 'v1', version: '2.0', createdAt: '2025-01-01T00:00:00.000Z' })

    const result = sortVersionsDesc([numbered, draft])

    expect(result.map(version => version.id)).toEqual(['draft', 'v1'])
  })

  it('orders versions with no stored model by createdAt, newest first', () => {
    const olderDraft = createVersionSummary({ id: 'draft1', version: null, createdAt: '2024-01-01T00:00:00.000Z' })
    const newerDraft = createVersionSummary({ id: 'draft2', version: null, createdAt: '2024-02-01T00:00:00.000Z' })

    const result = sortVersionsDesc([olderDraft, newerDraft])

    expect(result.map(version => version.id)).toEqual(['draft2', 'draft1'])
  })
})

describe('nextVersionNumber', () => {
  it.each([
    { case: 'without versions', versions: [], major: '1.0.0', minor: '1.0.0' },
    { case: 'with several majors', versions: ['1.0.0', '1.1.0', '2.0.0'], major: '3.0.0', minor: '2.1.0' },
    { case: 'by number, not by text', versions: ['1.0.0', '1.10.0', '1.9.0'], major: '2.0.0', minor: '1.11.0' },
    { case: 'with a patch', versions: ['2.0.1'], major: '3.0.0', minor: '2.1.0' },
    {
      case: 'without unreadable numbers',
      versions: ['1.0.0', '9.x', '', 'Version 5.0.0'],
      major: '2.0.0',
      minor: '1.1.0',
    },
  ])('gives the next numbers $case', ({ versions, major, minor }) => {
    expect(nextVersionNumber(versions, 'MAJOR')).toBe(major)
    expect(nextVersionNumber(versions, 'MINOR')).toBe(minor)
  })
})

describe('nextVersionNumber with a base version', () => {
  const versions = ['1.0.0', '1.1.0', '2.0.0']

  it.each([
    { case: 'within the major of the base version', baseVersion: '1.0.0', minor: '1.2.0' },
    { case: 'within the highest major', baseVersion: '2.0.0', minor: '2.1.0' },
    { case: 'from the highest version without a base version', baseVersion: null, minor: '2.1.0' },
    { case: 'from the highest version for an unreadable base version', baseVersion: '9.x', minor: '2.1.0' },
  ])('counts the minor $case', ({ baseVersion, minor }) => {
    expect(nextVersionNumber(versions, 'MINOR', baseVersion)).toBe(minor)
  })

  it('counts the major from the highest version', () => {
    expect(nextVersionNumber(versions, 'MAJOR', '1.0.0')).toBe('3.0.0')
  })
})

describe('expectedVersionNumbers', () => {
  it('counts the numbers before each increment', () => {
    expect(expectedVersionNumbers(['1.0.0', '1.1.0', '2.0.0'], ['MINOR', 'MINOR', 'MAJOR', 'MINOR'])).toEqual([
      '2.1.0',
      '2.2.0',
      '3.0.0',
      '3.1.0',
    ])
  })
})

describe('mapDatastructureVersionFormToApiData', () => {
  it('maps form data and diagram/model payload to put data', () => {
    const formData = createVersionFormData()
    const diagram = emptyDiagram()
    const model = { $id: 'http://civitas.org/model/test', type: 'object', properties: {} }

    const styles = { nodePositions: { Alpha: { x: 10, y: 20 } } }

    const result = mapDatastructureVersionFormToApiData(formData, diagram, model, styles)

    // The registry owns the version, so the client does not send one.
    expect(result).toEqual({
      id: formData.id,
      description: formData.description,
      modelName: formData.modelName,
      model,
      styles,
      importedStructureUrns: [],
    })
  })

  it('records the published structures the diagram was built from', () => {
    const formData = createVersionFormData()
    const imported = [
      {
        urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
        name: 'ThingTree',
      },
      {
        urn: 'urn:core:platform:civitas:datastructure:frost:c415dee9-6cad-8a43-9ad3-1e8b3903c57a:2.1.0',
        name: 'Things',
      },
    ]
    const diagram = { ...emptyDiagram(), importedStructures: imported }

    const result = mapDatastructureVersionFormToApiData(formData, diagram, null, null)

    // Derived from the diagram, like the model document — the pin carries the version, because a
    // later version of a structure must leave this one untouched.
    expect(result.importedStructureUrns).toEqual(imported.map(structure => structure.urn))
  })

  it('saves the attributes in the order they were moved to', () => {
    const moved = diagram(
      'Sensors',
      [
        cls('c1', 'Sensor', [
          { id: 'a2', name: 'model' },
          { id: 'a0', name: 'id' },
          { id: 'a1', name: 'name' },
        ]),
      ],
      [],
    )

    const persisted = JSON.parse(
      JSON.stringify(
        mapDatastructureVersionFormToApiData(createVersionFormData(), moved, exportToJsonSchema(moved), null),
      ),
    )

    expect(Object.keys(persisted.model.$defs.Sensor.properties)).toEqual(['model', 'id', 'name'])
  })

  it('keeps cardinality and role of the part of a composition through save and load', () => {
    const drawn = diagram(
      'Stations',
      [cls('t', 'Station', []), cls('s', 'Sensor', [])],
      [rel('r1', 'composition', 's', 't', { sourceMultiplicity: '1..*', sourceRole: 'sensors' })],
    )

    const persisted = JSON.parse(
      JSON.stringify(
        mapDatastructureVersionFormToApiData(createVersionFormData(), drawn, exportToJsonSchema(drawn), null),
      ),
    )
    const loaded = buildSessionFromVersion(createVersionDetail({ modelName: 'Stations', model: persisted.model }))

    expect(loaded.diagram.edges[0].data.relationship).toMatchObject({
      sourceMultiplicity: '1..*',
      sourceRole: 'sensors',
    })
  })

  it('sends no styles when the save carries no diagram', () => {
    const result = mapDatastructureVersionFormToApiData(createVersionFormData(), null, null, null)

    expect(result.styles).toBeNull()
  })

  it('keeps the stored pins when the save carries no diagram', () => {
    const pinned = ['urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0']

    const result = mapDatastructureVersionFormToApiData(createVersionFormData(), null, null, null, pinned)

    expect(result.importedStructureUrns).toEqual(pinned)
  })
})

describe('parseDatastructureVersionFormData', () => {
  it('uses draft schema in draft mode and returns success with data', () => {
    const values = createVersionFormData({
      description: '',
      modelName: null,
      nodes: [],
    })

    const result = parseDatastructureVersionFormData(values, true)

    expect(result.success).toBe(true)
    assert(result.success)
    expect(result.data).toBeDefined()
  })

  it('uses available schema in non-draft mode and returns success with data', () => {
    const values = createVersionFormData({
      description: 'valid description',
      modelName: 'Valid Model',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: {
              id: 'element-1',
              type: 'class',
              name: 'Customer',
              attributes: [],
              operations: [],
            },
            label: 'Customer',
          },
        },
      ],
    })

    const result = parseDatastructureVersionFormData(values, false)

    expect(result.success).toBe(true)
    assert(result.success)
    expect(result.data).toBeDefined()
  })

  it('returns error when available schema validation fails', () => {
    const values = createVersionFormData({
      description: '',
      modelName: null,
      nodes: [],
    })

    const result = parseDatastructureVersionFormData(values, false)

    expect(result.success).toBe(false)
    assert(!result.success)
    expect(result.error).toBeDefined()
  })
})

describe('buildSessionFromVersion', () => {
  it('draws the model when nobody drew a diagram', () => {
    // A version created over the API, or generated from a Data source, carries a model and no
    // diagram. Its content is right there, so the canvas must not open empty.
    const version = createVersionDetail({
      modelName: 'ThingsPortTarget',
      styles: null,
      model: {
        $schema: 'https://json-schema.org/draft/2020-12/schema',
        title: 'ThingsPortTarget',
        type: 'object',
        properties: {
          name: { type: 'string' },
          properties: {
            type: 'object',
            properties: { reference: { type: 'string', 'x-core-primaryKey': true } },
            required: ['reference'],
          },
        },
        required: ['name', 'properties'],
      },
    })

    const result = buildSessionFromVersion(version)

    expect(result.diagram.nodes.map(node => node.data.element.name)).toEqual([
      'ThingsPortTarget',
      'ThingsPortTargetProperties',
    ])
    // Reading a stored model is not a change the modeller made.
    expect(result.isDirty).toBe(false)
  })

  it('runs an opened edge from the right of its target to the left of its source', () => {
    const version = createVersionDetail({ model: modelOfTwoClasses })

    const { diagram } = buildSessionFromVersion(version)

    expect(diagram.edges).toHaveLength(1)
    expect(diagram.edges[0]).toMatchObject({ sourceHandle: 'left', targetHandle: 'right' })
  })

  it('places the elements at the positions of the saved styles', () => {
    const version = createVersionDetail({
      model: modelOfTwoClasses,
      styles: { viewport: { x: 1, y: 2, zoom: 3 }, nodePositions: { Beta: { x: 500, y: 600 } } },
    })

    const { diagram } = buildSessionFromVersion(version)

    const beta = diagram.nodes.find(node => node.data.element.name === 'Beta')
    const alpha = diagram.nodes.find(node => node.data.element.name === 'Alpha')
    expect(beta?.position).toEqual({ x: 500, y: 600 })
    expect(alpha?.position).not.toEqual({ x: 500, y: 600 })
    expect(diagram.viewport).toBeUndefined()
  })

  it('reads the positions of old styles that hold a whole diagram', () => {
    const oldNode = (id: string, name: string, x: number, y: number) => ({
      id: `node-${id}`,
      position: { x, y },
      data: { element: { id, name, type: 'class' } },
    })
    const version = createVersionDetail({
      model: modelOfTwoClasses,
      styles: { nodes: [oldNode('a', 'Alpha', 11, 12), oldNode('b', 'Beta', 21, 22)], edges: [] },
    })

    const { diagram } = buildSessionFromVersion(version)

    expect(diagram.nodes.map(node => node.position)).toEqual([
      { x: 11, y: 12 },
      { x: 21, y: 22 },
    ])
  })

  it('reads no model content from the styles', () => {
    const version = createVersionDetail({
      model: modelOfTwoClasses,
      styles: {
        nodePositions: {},
        nodes: [{ id: 'n', position: { x: 0, y: 0 }, data: { element: { id: 'n', name: 'Ghost', type: 'class' } } }],
      },
    })

    const names = buildSessionFromVersion(version).diagram.nodes.map(node => node.data.element.name)

    expect(names).toEqual(['Alpha', 'Beta'])
  })

  it('builds the pins from the pinned URNs and shows the logical URN as name', () => {
    const urn = 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0'
    const version = createVersionDetail({ model: modelOfTwoClasses, importedStructureUrns: [urn] })

    const { diagram } = buildSessionFromVersion(version)

    expect(diagram.importedStructures).toEqual([{ urn, name: logicalUrnOf(urn) }])
  })

  it('leaves the canvas empty for a model it cannot read', () => {
    const version = createVersionDetail({
      modelName: 'Alien',
      styles: null,
      model: { $defs: { Thing: { type: 'object', title: 'Thing', properties: { when: { type: 'timestamp' } } } } },
    })

    expect(buildSessionFromVersion(version).diagram.nodes).toHaveLength(0)
  })

  it('prefers explicit sessionId and modelName over the model title', () => {
    const created = new Date('2024-01-01T10:00:00.000Z')
    const version = createVersionDetail({ modelName: 'Canonical Model Name', model: modelOfTwoClasses })

    const result = buildSessionFromVersion(version, 'session-123', created)

    expect(result.id).toBe('session-123')
    expect(result.name).toBe('Canonical Model Name')
    expect(result.diagram.name).toBe('Canonical Model Name')
    expect(result.isDirty).toBe(false)
    expect(result.dirtyFields).toEqual(new Set())
    expect(result.created).toBe(created)
  })

  it('names the session after the model title when the version has no model name', () => {
    const version = createVersionDetail({ modelName: null, model: modelOfTwoClasses })

    const result = buildSessionFromVersion(version)

    expect(result.name).toBe('Struct')
    expect(result.id).toBe(result.diagram.id)
    expect(result.created).toBe(result.lastModified)
  })

  it('falls back to an empty clean session when version data is missing', () => {
    const result = buildSessionFromVersion(null)

    expect(result.id).toBeTruthy()
    expect(result.name).toBe('Untitled Diagram')
    expect(result.diagram.name).toBe('Untitled Diagram')
    expect(result.diagram.nodes).toEqual([])
    expect(result.diagram.edges).toEqual([])
    expect(result.isDirty).toBe(false)
    expect(result.dirtyFields).toEqual(new Set())
    expect(result.lastModified).toBeInstanceOf(Date)
    expect(result.created).toBeInstanceOf(Date)
  })
})

describe('root designation round-trip through the saved model', () => {
  it('keeps the isRoot flag across save payload and session rebuild', () => {
    const flagged = {
      id: 'node-a',
      type: 'class',
      position: { x: 0, y: 0 },
      data: {
        element: { id: 'a', name: 'Alpha', type: 'class', isRoot: true, attributes: [], operations: [] },
        label: 'Alpha',
      },
    }
    const other = {
      id: 'node-b',
      type: 'class',
      position: { x: 0, y: 0 },
      data: {
        element: { id: 'b', name: 'Beta', type: 'class', attributes: [], operations: [] },
        label: 'Beta',
      },
    }
    const diagram = {
      id: 'diagram-1',
      name: 'Struct',
      nodes: [flagged, other],
      edges: [],
      lastModified: new Date(0),
      isDirty: false,
    } as unknown as DatastructureDiagram

    const payload = mapDatastructureVersionFormToApiData(
      {
        id: 'v1',
        version: '1.0.0',
        description: '',
        dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
        modelName: 'Struct',
        nodes: diagram.nodes,
        edges: diagram.edges,
      },
      diagram,
      exportToJsonSchema(diagram),
      null,
    )
    // The designation must survive JSON.
    const persisted = JSON.parse(JSON.stringify(payload)) as { model: Record<string, unknown> }
    const session = buildSessionFromVersion({
      model: persisted.model,
      styles: null,
      modelName: 'Struct',
    } as DatastructureVersion)

    const rebuilt = session.diagram.nodes.map(node => node.data.element)
    expect(rebuilt.map(element => element.isRoot)).toEqual([true, undefined])
  })
})

describe('getDatastructureFieldOptions', () => {
  const classNode = (id: string, name: string, attributes: string[], isRoot?: boolean) => ({
    id: `node-${id}`,
    type: 'class',
    position: { x: 0, y: 0 },
    data: {
      element: {
        id,
        name,
        type: 'class',
        isRoot,
        attributes: attributes.map(attribute => ({ id: `${id}-${attribute}`, name: attribute, type: 'String' })),
        operations: [],
      },
      label: name,
    },
  })

  const enumNode = (id: string, name: string) => ({
    id: `node-${id}`,
    type: 'enumeration',
    position: { x: 0, y: 0 },
    data: {
      element: { id, name, type: 'enumeration', literals: [{ id: `${id}-l`, name: 'LITERAL' }] },
      label: name,
    },
  })

  const modelOf = (nodes: unknown[]) =>
    inlinedRootModel({ id: 'diagram-1', name: 'Struct', nodes, edges: [] } as unknown as DatastructureDiagram)

  const versionOf = (over: Partial<Pick<DatastructureVersion, 'model' | 'styles' | 'modelName'>>) =>
    ({ model: null, styles: null, modelName: 'Struct', ...over }) as DatastructureVersion

  it('offers the attributes of the root class when an enumeration comes first', () => {
    const model = modelOf([enumNode('e1', 'Colour'), classNode('c1', 'Building', ['name', 'geom'])])

    const options = getDatastructureFieldOptions(versionOf({ model }))

    expect(options).toEqual([
      { value: 'name', label: 'name' },
      { value: 'geom', label: 'geom' },
    ])
  })

  it('offers the attributes of the designated root when several classes exist', () => {
    const model = modelOf([classNode('c1', 'Address', ['street']), classNode('c2', 'Building', ['name'], true)])

    const options = getDatastructureFieldOptions(versionOf({ model }))

    expect(options).toEqual([{ value: 'name', label: 'name' }])
  })

  it('reads the persisted model and ignores the styles', () => {
    const model = {
      title: 'Building',
      type: 'object',
      properties: { modelField: { type: 'string' } },
    }
    const styles = { nodes: [classNode('c1', 'Building', ['styleField'])], edges: [] }

    const options = getDatastructureFieldOptions(versionOf({ model, styles }))

    expect(options).toEqual([{ value: 'modelField', label: 'modelField' }])
  })

  it('returns no options for an absent or missing version instead of throwing', () => {
    expect(getDatastructureFieldOptions(versionOf({}))).toEqual([])
    expect(getDatastructureFieldOptions(undefined)).toEqual([])
  })
})

/**
 * The editor rebuilds the diagram from the stored model, so the provable statement is that a
 * rebuilt diagram exports the same model again. This is rehydration, not reload: the payload comes
 * from the test, not from the server.
 */
describe('the exported model survives a save/rehydrate round-trip', () => {
  const formOf = (): DatastructureVersionFormData =>
    ({
      id: 'v1',
      version: '1.0.0',
      description: '',
      dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
      modelName: 'Struct',
    }) as DatastructureVersionFormData

  const noEdit = (diagram: DatastructureDiagram) => diagram

  const roundTrip = (
    diagram: DatastructureDiagram,
    edit: (diagram: DatastructureDiagram) => DatastructureDiagram = noEdit,
  ) => {
    const { model: before, styles } = buildDatastructureModelPayload(diagram)
    const form = { ...formOf(), modelName: diagram.name }
    const persisted = JSON.parse(JSON.stringify(mapDatastructureVersionFormToApiData(form, diagram, before, styles)))
    const rehydrated = buildSessionFromVersion(persisted as DatastructureVersion).diagram
    return { before, after: buildDatastructureModelPayload(edit(rehydrated)).model, rehydrated }
  }

  it.each(datastructureFixtures)('$label exports an equivalent model after rehydration', ({ diagram }) => {
    const { before, after } = roundTrip(diagram)
    expect(after).toEqual(before)
  })

  it.each(datastructureFixtures)('$label opens from the served model with each element once', ({ diagram }) => {
    const { model: before } = buildDatastructureModelPayload(diagram)
    const version = { model: servedModel(diagram), styles: null, modelName: diagram.name } as DatastructureVersion

    const opened = buildSessionFromVersion(version).diagram

    expect(opened.nodes).toHaveLength(diagram.nodes.length)
    expect(buildDatastructureModelPayload(opened).model).toEqual(before)
  })

  const idsOf = (model: Record<string, unknown>) =>
    Object.entries((model.$defs ?? {}) as Record<string, { $id?: string }>).map(([key, def]) => [key, def.$id])

  const refsOf = (model: Record<string, unknown>): string[] => {
    const refs: string[] = []
    const walk = (node: unknown) => {
      if (Array.isArray(node)) return node.forEach(walk)
      if (!node || typeof node !== 'object') return
      for (const [key, value] of Object.entries(node)) {
        if (key === '$ref' && typeof value === 'string') refs.push(value)
        else walk(value)
      }
    }
    walk(model.$defs)
    return refs.sort()
  }

  it.each(datastructureFixtures)('$label keeps its Element identities across the round-trip', ({ diagram }) => {
    const { before, after } = roundTrip(diagram)

    expect(idsOf(after)).toEqual(idsOf(before))
    expect(refsOf(after)).toEqual(refsOf(before))
    expect(after.$ref).toBe(before.$ref)
  })

  it('names every member by its key and every cross-reference by a local pointer', () => {
    const { before } = roundTrip(fixtureNamed('four cross-referencing elements under one root'))
    const pointer = (name: string) => `#/$defs/${name}`

    expect(idsOf(before)).toEqual([
      ['Station', undefined],
      ['Measurement', undefined],
      ['Reading', undefined],
      ['Alert', undefined],
    ])
    // Measurement appears twice: both Reading and Alert inherit it.
    expect(refsOf(before)).toEqual([
      pointer('Alert'),
      pointer('Measurement'),
      pointer('Measurement'),
      pointer('Reading'),
    ])
    expect(before.$ref).toBe(pointer('Station'))
  })

  const fixtureNamed = (label: string) => {
    const fixture = datastructureFixtures.find(candidate => candidate.label === label)
    assert(fixture, `no fixture labelled "${label}"`)
    return fixture.diagram
  }

  it('keeps the positions across the round-trip', () => {
    const source = { ...fixtureNamed('composition') }
    source.nodes = source.nodes.map((node, index) => ({ ...node, position: { x: 100 * (index + 1), y: 7 } }))

    const { rehydrated } = roundTrip(source)

    expect(rehydrated.nodes.map(node => node.position)).toEqual(source.nodes.map(node => node.position))
  })

  it('keeps the positions of two classes with the same name', () => {
    const [first, second] = [cls('a', 'Same', []), cls('b', 'Same', [])]
    const source = {
      ...diagram('Struct', [first, second], []),
      nodes: [
        { ...first, position: { x: 11, y: 12 } },
        { ...second, position: { x: 21, y: 22 } },
      ],
    } as unknown as DatastructureDiagram
    source.nodes[0].data.element.isRoot = true

    const { rehydrated } = roundTrip(source)

    expect(rehydrated.nodes.map(node => node.position)).toEqual([
      { x: 11, y: 12 },
      { x: 21, y: 22 },
    ])
  })

  it('moving a node changes no part of the exported model', () => {
    const moveFirstNode = (diagram: DatastructureDiagram): DatastructureDiagram => ({
      ...diagram,
      nodes: diagram.nodes.map((node, index) => (index === 0 ? { ...node, position: { x: 512, y: 64 } } : node)),
      viewport: { x: 10, y: 20, zoom: 2 },
    })

    const { before, after } = roundTrip(fixtureNamed('composition'), moveFirstNode)
    expect(after).toEqual(before)
  })
})

describe('buildValidatedVersionModel', () => {
  it('saves the descriptions of a class and an enumeration into the model', () => {
    const station = cls('s', 'Station', [], { isRoot: true })
    const unit = enm('u', 'Unit', ['CELSIUS'])
    const described = diagram(
      'Stations',
      [
        { ...station, data: { ...station.data, element: { ...station.data.element, documentation: 'A station' } } },
        { ...unit, data: { ...unit.data, element: { ...unit.data.element, documentation: 'A unit' } } },
      ],
      [
        {
          id: 'e1',
          type: 'composition',
          source: 'node-u',
          target: 'node-s',
          data: { relationship: { id: 'e1', type: 'composition', source: 'u', target: 's' } },
        },
      ],
    )

    const result = buildValidatedVersionModel(described)

    assert(result.success)
    const defs = (result.model as { $defs: Record<string, { description?: string }> }).$defs
    expect(defs.Station.description).toBe('A station')
    expect(defs.Unit.description).toBe('A unit')
  })

  const validDiagram = datastructureFixtures[0].diagram

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('returns the exported model and styles of a valid diagram', () => {
    const { model, styles } = buildDatastructureModelPayload(validDiagram)

    expect(buildValidatedVersionModel(validDiagram)).toEqual({ success: true, model, styles })
  })

  it('returns no model and no styles without a diagram or without nodes', () => {
    const empty = { success: true, model: null, styles: null }
    expect(buildValidatedVersionModel(null)).toEqual(empty)
    expect(buildValidatedVersionModel(diagram('Empty', [], []))).toEqual(empty)
  })

  it('fails with the root failure when the diagram has no single root', () => {
    const withoutRoot = diagram('Two', [cls('a', 'First', []), cls('b', 'Second', [])], [])

    const result = buildValidatedVersionModel(withoutRoot)

    assert(!result.success && result.reason === 'export')
    expect(result.failure.code).toBe('ambiguousRoot')
  })

  it('fails when the model does not match the CORE schema', () => {
    const issues = [{ code: 'custom', message: 'invalid', path: [] }]
    vi.spyOn(DataStructureDraftSchema, 'safeParse').mockReturnValueOnce({
      success: false,
      error: { issues },
    } as unknown as ReturnType<typeof DataStructureDraftSchema.safeParse>)
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})

    expect(buildValidatedVersionModel(validDiagram)).toEqual({ success: false, reason: 'schema' })
    expect(consoleError).toHaveBeenCalled()
  })
})

describe('versionLabel', () => {
  it('names a numbered version by its number and an unnumbered one by the draft label', () => {
    expect(versionLabel('1.0.0', 'Draft')).toBe('Version 1.0.0')
    expect(versionLabel(null, 'Draft')).toBe('Draft')
  })
})

describe('versionStatusChangeErrorMessage', () => {
  const translate = (key: string, values?: Record<string, string>) =>
    values ? `${key} ${JSON.stringify(values)}` : key
  const tVersions = translate as unknown as Parameters<typeof versionStatusChangeErrorMessage>[1]
  const tCommon = translate as unknown as Parameters<typeof versionStatusChangeErrorMessage>[2]

  it.each([
    ['in use', mockApiError(409, 'still referenced', 'urn:civitas:error:RESOURCE_IN_USE'), 'errors.inUseError'],
    [
      'without a root class',
      mockApiError(400, 'The model has no single root', 'urn:civitas:error:MODEL_ROOT_MISSING'),
      'errors.modelRootMissingError',
    ],
    [
      'with classes not connected to the root class',
      mockApiError(400, 'Unreachable', 'urn:civitas:error:MODEL_MEMBER_UNREACHABLE', {
        memberNames: ['Orphan', 'Lost'],
      }),
      'errors.modelMemberUnreachableError {"names":"Orphan, Lost"}',
    ],
    ['for any other reason', new Error('request failed'), 'errors.statusChangeError'],
  ])('explains a status change that failed %s', (_case, error, message) => {
    expect(versionStatusChangeErrorMessage(error, tVersions, tCommon)).toBe(message)
  })
})

describe('versionCreationErrorMessage', () => {
  const translate = ((key: string) => key) as unknown as Parameters<typeof versionCreationErrorMessage>[1]

  it.each([
    [
      'its number was just taken',
      mockApiError(409, 'Version 2.1.0 already exists', 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'),
      'errors.versionNumberTaken',
    ],
    [
      'the model registry cannot be reached',
      mockApiError(503, 'The model registry is currently unavailable', 'urn:civitas:error:REGISTRY_UNAVAILABLE'),
      'errors.registryUnavailable',
    ],
    ['of any other reason', new Error('request failed'), 'errors.creationError'],
  ])('explains a creation that failed because %s', (_case, error, message) => {
    expect(versionCreationErrorMessage(error, translate)).toBe(message)
  })
})

describe('duplicationErrorMessage', () => {
  const translate = ((key: string) => key) as unknown as Parameters<typeof duplicationErrorMessage>[1]

  it.each([
    ['the permission is missing', mockApiError(403, 'Forbidden'), 'errors.duplicationForbidden'],
    [
      'a reference cannot be used',
      mockApiError(400, 'Refused', 'urn:civitas:error:MODEL_REFERENCE_NOT_AVAILABLE'),
      'errors.duplicationReferenceUnavailable',
    ],
    [
      'the model is missing',
      mockApiError(409, 'Missing', 'urn:civitas:error:MODEL_MISSING'),
      'errors.duplicationModelMissing',
    ],
    [
      'its number was just taken',
      mockApiError(409, 'Version 2.1.0 already exists', 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'),
      'errors.duplicationNumberTaken',
    ],
    [
      'the model registry cannot be reached',
      mockApiError(503, 'The model registry is currently unavailable', 'urn:civitas:error:REGISTRY_UNAVAILABLE'),
      'errors.duplicationRegistryUnavailable',
    ],
    ['of any other reason', new Error('request failed'), 'errors.duplicationError'],
  ])('explains a copy that failed because %s', (_case, error, message) => {
    expect(duplicationErrorMessage(error, translate)).toBe(message)
  })
})

describe('getDatastructureVersionHref', () => {
  it('opens the structure definition tab of the data structure with the version', () => {
    expect(getDatastructureVersionHref('ds-1', 'v-1')).toBe('/datastructures/ds-1?tab=structureDefinition&version=v-1')
  })
})

describe('type in the list of data structures', () => {
  it('is the type of the data structure, and its version rows have none', () => {
    const structure: Datastructure = { ...createDatastructure(['1.0.0', '2.0.0']), type: 'STANDARD' }

    const [row] = mapDatastructuresApiToListData([structure])

    expect(row.type).toBe('STANDARD')
    expect(row.versions.map(version => version.type)).toEqual([null, null])
  })
})

describe('highestNumberedVersion', () => {
  it('skips a version without a number', () => {
    const structure = createDatastructure(['1.0.0', '2.0.0'])
    structure.dataStructureVersions.push(createVersionSummary({ id: 'draft', version: null }))

    expect(highestNumberedVersion(structure.dataStructureVersions)?.version).toBe('2.0.0')
  })

  it('is null without a numbered version, and the list row has no origin', () => {
    const structure = createDatastructure([])
    structure.dataStructureVersions.push(createVersionSummary({ id: 'draft', version: null }))

    expect(highestNumberedVersion(structure.dataStructureVersions)).toBeNull()
    expect(mapDatastructuresApiToListData([structure])[0]).toMatchObject({ type: 'CUSTOM', origin: null })
  })
})
