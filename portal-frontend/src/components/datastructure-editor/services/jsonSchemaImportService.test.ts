import { describe, expect, it } from 'vitest'

import { servedModel, servedRootWithPart } from '@/test-support/datastructureFixtures'

import type { DatastructureDiagram, DatastructureNode } from '../types/diagram'
import type { DatastructureElement } from '../types/elements'
import { exportToJsonSchema } from './jsonSchemaExportService'
import {
  diagramFromJsonSchema,
  importFromJsonSchema,
  rootClassKeyOf,
  SchemaImportError,
} from './jsonSchemaImportService'

type JsonSchemaObject = Record<string, unknown>

const node = (element: DatastructureElement, position = { x: 0, y: 0 }): DatastructureNode =>
  ({
    id: `node-${element.id}`,
    type: element.type,
    position,
    data: { element, label: element.name },
  }) as DatastructureNode

const diagram = (
  elements: DatastructureElement[],
  edges: DatastructureDiagram['edges'] = [],
): DatastructureDiagram => ({
  id: 'diagram-1',
  name: 'Structure',
  nodes: elements.map(element => node(element)),
  edges,
  lastModified: new Date('2026-01-01'),
  isDirty: false,
})

const composition = (
  partId: string,
  containerId: string,
  multiplicity: string,
  role?: string,
): DatastructureDiagram['edges'][number] =>
  ({
    id: `edge-${partId}-${containerId}`,
    source: partId,
    target: containerId,
    type: 'composition',
    data: {
      relationship: {
        id: `rel-${partId}-${containerId}`,
        type: 'composition',
        source: partId,
        target: containerId,
        sourceMultiplicity: multiplicity,
        ...(role ? { sourceRole: role } : {}),
      },
    },
  }) as DatastructureDiagram['edges'][number]

const inheritance = (childId: string, parentId: string): DatastructureDiagram['edges'][number] =>
  ({
    id: `edge-${childId}-${parentId}`,
    source: childId,
    target: parentId,
    type: 'inheritance',
    data: {
      relationship: { id: `rel-${childId}-${parentId}`, type: 'inheritance', source: childId, target: parentId },
    },
  }) as DatastructureDiagram['edges'][number]

/**
 * Exports a diagram, reads it back, and exports again. Two diagrams cannot be compared — the
 * import mints its own identifiers and places the classes itself — but two documents can, and the
 * document is what the platform stores and every reader interprets.
 */
const roundTrip = (source: DatastructureDiagram): { first: JsonSchemaObject; second: JsonSchemaObject } => {
  const first = exportToJsonSchema(source)
  const second = exportToJsonSchema(diagramFromJsonSchema(first, source.name))
  return { first, second }
}

const expectRoundTrip = (source: DatastructureDiagram) => {
  const { first, second } = roundTrip(source)
  expect(second).toEqual(first)
}

describe('importFromJsonSchema — round trip against the export', () => {
  it('keeps a class with its attributes, types and multiplicities', () => {
    expectRoundTrip(
      diagram([
        {
          id: 'e1',
          name: 'Station',
          type: 'class',
          documentation: 'A measuring station',
          attributes: [
            { id: 'a1', name: 'reference', type: 'String', isId: true, multiplicity: '1..1' },
            { id: 'a2', name: 'height', type: 'Number', multiplicity: '0..1' },
            { id: 'a3', name: 'builtAt', type: 'DateTime', multiplicity: '1..1' },
            { id: 'a4', name: 'active', type: 'Boolean', multiplicity: '1..1' },
            { id: 'a5', name: 'floors', type: 'Integer', multiplicity: '1..1' },
            { id: 'a6', name: 'key', type: 'Uuid', multiplicity: '1..1' },
            { id: 'a7', name: 'since', type: 'Date', multiplicity: '0..1' },
            { id: 'a8', name: 'tags', type: 'String', multiplicity: '*' },
            { id: 'a9', name: 'codes', type: 'String', multiplicity: '2..5' },
          ],
          operations: [],
        },
      ]),
    )
  })

  it('keeps a geometry attribute with its reference system', () => {
    expectRoundTrip(
      diagram([
        {
          id: 'e1',
          name: 'Site',
          type: 'class',
          attributes: [
            {
              id: 'a1',
              name: 'location',
              type: 'Point',
              multiplicity: '1..1',
              meta: { gisInfo: { crs: 'EPSG:25832' } },
            },
            { id: 'a2', name: 'area', type: 'Polygon', multiplicity: '0..1' },
          ],
          operations: [],
        },
      ]),
    )
  })

  it('keeps a default value', () => {
    expectRoundTrip(
      diagram([
        {
          id: 'e1',
          name: 'Sensor',
          type: 'class',
          attributes: [{ id: 'a1', name: 'unit', type: 'String', multiplicity: '1..1', defaultValue: 'degC' }],
          operations: [],
        },
      ]),
    )
  })

  it('keeps a composition, its role and its multiplicity', () => {
    expectRoundTrip(
      diagram(
        [
          { id: 'e1', name: 'Thing', type: 'class', attributes: [], operations: [], isRoot: true },
          {
            id: 'e2',
            name: 'Datastream',
            type: 'class',
            attributes: [{ id: 'a1', name: 'name', type: 'String', multiplicity: '1..1' }],
            operations: [],
          },
          { id: 'e3', name: 'Location', type: 'class', attributes: [], operations: [] },
        ],
        [
          // A collection under a role that is not the part's own name, and a mandatory single part.
          composition('e2', 'e1', '1..*', 'datastreams'),
          composition('e3', 'e1', '1..1'),
        ],
      ),
    )
  })

  it('keeps inheritance', () => {
    expectRoundTrip(
      diagram(
        [
          {
            id: 'e1',
            name: 'Measurement',
            type: 'class',
            attributes: [{ id: 'a1', name: 'result', type: 'Number', multiplicity: '1..1' }],
            operations: [],
            isRoot: true,
          },
          {
            id: 'e2',
            name: 'Reading',
            type: 'class',
            attributes: [{ id: 'a2', name: 'unit', type: 'String', multiplicity: '1..1' }],
            operations: [],
          },
        ],
        [inheritance('e1', 'e2')],
      ),
    )
  })

  it('keeps an enumeration, including a numeric literal', () => {
    expectRoundTrip(
      diagram(
        [
          { id: 'e1', name: 'Station', type: 'class', attributes: [], operations: [], isRoot: true },
          {
            id: 'e2',
            name: 'Quality',
            type: 'enumeration',
            literals: [
              { id: 'l1', name: 'good' },
              { id: 'l2', name: 'poor', value: 'bad' },
              { id: 'l3', name: 'one', value: 1 },
            ],
          },
        ],
        [composition('e2', 'e1', '0..1')],
      ),
    )
  })

  it('keeps the description of an enumeration', () => {
    expectRoundTrip(
      diagram(
        [
          { id: 'e1', name: 'Station', type: 'class', attributes: [], operations: [], isRoot: true },
          {
            id: 'e2',
            name: 'Quality',
            type: 'enumeration',
            documentation: 'How good a reading is',
            literals: [{ id: 'l1', name: 'good' }],
          },
        ],
        [composition('e2', 'e1', '0..1')],
      ),
    )
  })

  it('keeps the root designation', () => {
    const { first, second } = roundTrip(
      diagram(
        [
          { id: 'e1', name: 'Thing', type: 'class', attributes: [], operations: [], isRoot: true },
          { id: 'e2', name: 'Part', type: 'class', attributes: [], operations: [] },
        ],
        [composition('e2', 'e1', '0..1')],
      ),
    )

    expect(first.$ref).toBe('#/$defs/Thing')
    expect(second.$ref).toBe('#/$defs/Thing')
  })

  it('keeps an external reference', () => {
    expectRoundTrip(
      diagram([
        {
          id: 'e1',
          name: 'Station',
          type: 'class',
          attributes: [
            {
              id: 'a1',
              name: 'owner',
              type: { id: 't1', name: 'Party', isExternal: true, href: 'https://example.org/party.json' },
              multiplicity: '1..1',
            },
          ],
          operations: [],
        },
      ]),
    )
  })
})

describe('a class that contains itself', () => {
  const folder = diagram(
    [{ id: 'e1', name: 'Folder', type: 'class', attributes: [], operations: [], isRoot: true }],
    [composition('e1', 'e1', '*', 'subfolders')],
  )

  it('is exported as a property that references its own definition', () => {
    const document = exportToJsonSchema(folder)
    const definitions = document.$defs as Record<string, JsonSchemaObject>
    const ownDefinition = Object.values(definitions).find(definition => definition.title === 'Folder')

    expect(JSON.stringify(ownDefinition?.properties)).toContain(`"$ref":"#/$defs/Folder"`)
  })

  it('is refused when it is a required part', () => {
    const required = diagram(
      folder.nodes.map(node => node.data.element),
      [composition('e1', 'e1', '1')],
    )

    expect(() => exportToJsonSchema(required)).toThrow(
      expect.objectContaining({ failure: { code: 'requiredSelfComposition', name: 'Folder' } }),
    )
  })

  it('is read back as a composition to itself', () => {
    const read = diagramFromJsonSchema(exportToJsonSchema(folder), 'Structure')

    expect(read.edges).toHaveLength(1)
    expect(read.edges[0].source).toBe(read.edges[0].target)
    expect(read.edges[0].data.relationship).toMatchObject({ type: 'composition', sourceRole: 'subfolders' })
    expectRoundTrip(folder)
  })
})

describe('importFromJsonSchema', () => {
  const structure = {
    $id: 'urn:core:platform:civitas:datastructure:frost:08794fc1-5b37-8b97-b2e0-d48233dc575d',
    title: 'Things',
    type: 'object',
    properties: { thing: { $ref: '#/$defs/Thing' } },
    $defs: {
      Thing: {
        type: 'object',
        title: 'Thing',
        properties: {
          name: { type: 'string' },
          properties: { $ref: '#/$defs/ThingProperties' },
        },
        required: ['name', 'properties'],
      },
      ThingProperties: {
        type: 'object',
        title: 'ThingProperties',
        properties: { reference: { type: 'string', 'x-core-primaryKey': true } },
        required: ['reference'],
      },
    },
  }

  it('reads a published port structure', () => {
    const imported = importFromJsonSchema(structure)

    expect(imported.nodes.map(n => n.data.element.name)).toEqual(['Thing', 'ThingProperties'])
    const thing = imported.nodes[0].data.element
    // The bag is a class of its own, so the reference is a field with a type, and the link to it
    // is a composition.
    expect(imported.edges).toHaveLength(1)
    expect(imported.edges[0].type).toBe('composition')
    expect(thing.id).toBe(imported.edges[0].target)
  })

  it('marks the reference as the key', () => {
    const imported = importFromJsonSchema(structure)
    const bag = imported.nodes[1].data.element

    expect(bag.type).toBe('class')
    const reference = bag.type === 'class' ? bag.attributes[0] : null
    expect(reference?.isId).toBe(true)
    expect(reference?.multiplicity).toBe('1..1')
  })

  it('places the classes in rows from the root, and offsets them on request', () => {
    const imported = importFromJsonSchema(structure, { origin: { x: 100, y: 50 } })

    // The root first, its part in the row below: a chain reads top to bottom.
    expect(imported.nodes[0].position).toEqual({ x: 100, y: 50 })
    expect(imported.nodes[1].position.y).toBeGreaterThan(imported.nodes[0].position.y)
  })

  it('places each part of a chain one row below its container', () => {
    const chain = {
      title: 'Chain',
      $ref: '#/$defs/Root',
      $defs: {
        Root: { type: 'object', title: 'Root', properties: { a: { $ref: '#/$defs/A' } } },
        A: { type: 'object', title: 'A', properties: { b: { $ref: '#/$defs/B' } } },
        B: { type: 'object', title: 'B', properties: { name: { type: 'string' } } },
      },
    }

    const { nodes } = importFromJsonSchema(chain)
    const rowOf = (name: string) => nodes.find(node => node.data.element.name === name)?.position.y ?? NaN

    expect(rowOf('Root')).toBeLessThan(rowOf('A'))
    expect(rowOf('A')).toBeLessThan(rowOf('B'))
  })

  it('refuses a construct the platform does not write', () => {
    const alien = {
      $defs: {
        Thing: { type: 'object', title: 'Thing', properties: { when: { type: 'timestamp' } } },
      },
    }

    expect(() => importFromJsonSchema(alien)).toThrow(SchemaImportError)
    // The message names the construct, so the modeller learns what stopped the import.
    expect(() => importFromJsonSchema(alien)).toThrow(/timestamp/)
  })

  it('refuses a reference that leaves the document', () => {
    const dangling = {
      $defs: {
        Thing: { type: 'object', title: 'Thing', allOf: [{ $ref: 'https://example.org/other.json' }, {}] },
      },
    }

    expect(() => importFromJsonSchema(dangling)).toThrow(/inherits from outside/)
  })
})

describe('importFromJsonSchema — designated root and inherited shapes', () => {
  it('takes a wrapper that names its member by URN as the root, without a class of its own', () => {
    const urn = 'urn:core:platform:civitas:element:frost:9dfd7016-feb9-84a6-9511-9a50380ec49f:1.0.0'
    const document: JsonSchemaObject = {
      type: 'object',
      title: 'Wrapper',
      properties: { root: { $ref: urn } },
      $defs: { Thing: { $id: urn, type: 'object', title: 'Thing', properties: { name: { type: 'string' } } } },
    }

    const imported = importFromJsonSchema(document)

    expect(imported.nodes.map(n => n.data.element.name)).toEqual(['Thing'])
    expect(imported.nodes[0].data.element.isRoot).toBe(true)
  })

  it('lifts an inline object from the own shape of a class that inherits', () => {
    const document: JsonSchemaObject = {
      $ref: '#/$defs/Station',
      $defs: {
        Base: { type: 'object', title: 'Base', properties: { name: { type: 'string' } } },
        Station: {
          type: 'object',
          title: 'Station',
          allOf: [
            { $ref: '#/$defs/Base' },
            { type: 'object', properties: { position: { type: 'object', properties: { lat: { type: 'number' } } } } },
          ],
        },
      },
    }

    const imported = importFromJsonSchema(document)

    expect(imported.nodes.map(n => n.data.element.name)).toContain('StationPosition')
    expect(imported.edges.map(edge => edge.type).sort()).toEqual(['composition', 'inheritance'])
  })
})

describe('a free value', () => {
  const station: JsonSchemaObject = {
    $ref: '#/$defs/Station',
    $defs: {
      Station: {
        type: 'object',
        title: 'Station',
        properties: {
          quality: { type: 'object' },
          history: { type: 'array', items: { type: 'object' } },
          anything: {},
        },
      },
    },
  }

  const typesByName = () => {
    const element = importFromJsonSchema(station).nodes[0].data.element
    const attributes = element.type === 'class' ? element.attributes : []
    return Object.fromEntries(attributes.map(attribute => [attribute.name, attribute.type]))
  }

  it('reads an inline object without properties as String, like an empty schema', () => {
    expect(typesByName()).toEqual({ quality: 'String', history: 'String', anything: 'String' })
  })

  it('is written back as a string', () => {
    const defs = exportToJsonSchema(diagramFromJsonSchema(station, 'Station')).$defs as Record<string, JsonSchemaObject>
    const properties = defs.Station.properties as Record<string, JsonSchemaObject>

    expect(properties.quality).toEqual({ type: 'string' })
    expect(properties.history).toMatchObject({ type: 'array', items: { type: 'string' } })
  })
})

// H-13: a `ref…` string with format `uri` is an NGSI-LD Relationship. A save in the editor must not
// turn it into a plain Property.
describe('keywords the editor does not derive', () => {
  const parkingSpot: JsonSchemaObject = {
    $ref: '#/$defs/ParkingSpot',
    $defs: {
      ParkingSpot: {
        type: 'object',
        title: 'ParkingSpot',
        properties: {
          refDevice: { type: 'string', format: 'uri' },
          refSensors: {
            type: 'array',
            'x-core-ngsi-type': 'Relationship',
            items: { type: 'string', format: 'uri', description: 'A sensor' },
          },
          name: { type: 'string', 'x-core-ngsi-type': 'LanguageProperty', description: 'The name' },
          openedAt: { type: 'string', format: 'time' },
          contact: { type: 'string', format: 'email' },
          capacity: { type: 'integer', format: 'int32' },
        },
      },
    },
  }

  const attributesOf = (document: JsonSchemaObject) => {
    const element = importFromJsonSchema(document).nodes[0].data.element
    return element.type === 'class' ? element.attributes : []
  }

  const savedProperties = (document: JsonSchemaObject) => {
    const defs = exportToJsonSchema(diagramFromJsonSchema(document, 'ParkingSpot')).$defs as Record<
      string,
      JsonSchemaObject
    >
    return defs.ParkingSpot.properties as Record<string, JsonSchemaObject>
  }

  it('reads the format of a string as the format of the attribute', () => {
    const formats = Object.fromEntries(attributesOf(parkingSpot).map(attribute => [attribute.name, attribute.format]))
    expect(formats).toMatchObject({ refDevice: 'uri', refSensors: 'uri', openedAt: 'time', contact: 'email' })
    expect(formats.capacity).toBeUndefined()
  })

  it('keeps format uri, x-core-ngsi-type and other keywords from load to save unchanged', () => {
    const own = (parkingSpot.$defs as Record<string, JsonSchemaObject>).ParkingSpot
    expect(savedProperties(parkingSpot)).toEqual(own.properties)
  })

  it('keeps them through a second load and save', () => {
    const once = exportToJsonSchema(diagramFromJsonSchema(parkingSpot, 'ParkingSpot'))
    const twice = exportToJsonSchema(diagramFromJsonSchema(once, 'ParkingSpot'))
    expect(twice).toEqual(once)
  })

  it('writes the format of a String attribute into the schema', () => {
    const properties = exportToJsonSchema(
      diagram([
        {
          id: 'e1',
          name: 'ParkingSpot',
          type: 'class',
          attributes: [
            { id: 'a1', name: 'refDevice', type: 'String', format: 'uri' },
            { id: 'a2', name: 'refSensors', type: 'String', format: 'uri', multiplicity: '0..*' },
            { id: 'a3', name: 'since', type: 'Date', format: 'uri' },
          ],
          operations: [],
        },
      ]),
    ).$defs as Record<string, JsonSchemaObject>

    expect(properties.ParkingSpot.properties).toEqual({
      refDevice: { type: 'string', format: 'uri' },
      refSensors: { type: 'array', items: { type: 'string', format: 'uri' } },
      // Only a String value carries a format the editor sets; a format type keeps its own.
      since: { type: 'string', format: 'date' },
    })
  })

  it('never lets a kept keyword override a derived one', () => {
    const properties = exportToJsonSchema(
      diagram([
        {
          id: 'e1',
          name: 'ParkingSpot',
          type: 'class',
          attributes: [
            {
              id: 'a1',
              name: 'refDevice',
              type: 'String',
              format: 'uri',
              meta: { schemaKeywords: { type: 'integer', format: 'email', 'x-core-ngsi-type': 'Relationship' } },
            },
          ],
          operations: [],
        },
      ]),
    ).$defs as Record<string, JsonSchemaObject>

    expect(properties.ParkingSpot.properties).toEqual({
      refDevice: { type: 'string', format: 'uri', 'x-core-ngsi-type': 'Relationship' },
    })
  })
})

describe('importFromJsonSchema — member keys', () => {
  const document = {
    title: 'Struct',
    $ref: '#/$defs/Alpha',
    $defs: {
      Alpha: { type: 'object', title: 'Alpha', properties: { part: { $ref: '#/$defs/Beta' } } },
      Beta: { type: 'object', title: 'Beta', properties: { name: { type: 'string' } } },
    },
  }

  it('names the member key of every element', () => {
    const { nodes, keyByElementId } = importFromJsonSchema(document)

    const keys = nodes.map(imported => keyByElementId.get(imported.data.element.id))

    expect(keys).toEqual(['Alpha', 'Beta'])
  })
})

describe('diagramFromJsonSchema — styles', () => {
  const document = {
    title: 'Struct',
    $ref: '#/$defs/Alpha',
    $defs: {
      Alpha: { type: 'object', title: 'Alpha', properties: { part: { $ref: '#/$defs/Beta' } } },
      Beta: { type: 'object', title: 'Beta', properties: { name: { type: 'string' } } },
    },
  }

  const positionOf = (result: DatastructureDiagram, name: string) =>
    result.nodes.find(imported => imported.data.element.name === name)?.position

  it('replaces the automatic position with the saved one', () => {
    const styles = { nodePositions: { Beta: { x: 700, y: 800 } } }

    const result = diagramFromJsonSchema(document, undefined, styles)

    expect(positionOf(result, 'Beta')).toEqual({ x: 700, y: 800 })
  })

  it('keeps the automatic position of an element without a saved position', () => {
    const automatic = diagramFromJsonSchema(document)
    const styles = { nodePositions: { Beta: { x: 700, y: 800 } } }

    const result = diagramFromJsonSchema(document, undefined, styles)

    expect(positionOf(result, 'Alpha')).toEqual(positionOf(automatic, 'Alpha'))
  })

  it('sets no viewport', () => {
    const styles = { viewport: { x: 1, y: 2, zoom: 0.5 }, nodePositions: {} }

    expect(diagramFromJsonSchema(document, undefined, styles).viewport).toBeUndefined()
  })
})

describe('importFromJsonSchema — the served model', () => {
  const attribute = (id: string, name: string) => ({
    id,
    name,
    type: 'String' as const,
    multiplicity: '1..1',
  })

  const importServed = (source: DatastructureDiagram) => {
    const served = servedModel(source)
    return { served, imported: importFromJsonSchema(served), diagram: diagramFromJsonSchema(served, source.name) }
  }

  const expectSameModel = (source: DatastructureDiagram) => {
    const { diagram: imported } = importServed(source)
    expect(imported.nodes).toHaveLength(source.nodes.length)
    expect(exportToJsonSchema(imported)).toEqual(exportToJsonSchema(source))
  }

  it('reads a root with one part once each', () => {
    expectSameModel(
      diagram(
        [
          { id: 'e1', name: 'NeueKlasse', type: 'class', attributes: [attribute('a1', 'name')], operations: [] },
          { id: 'e2', name: 'NeueKlasse2', type: 'class', attributes: [attribute('a2', 'label')], operations: [] },
        ],
        [composition('e2', 'e1', '1..1')],
      ),
    )
  })

  it('reads an array of parts', () => {
    expectSameModel(
      diagram(
        [
          { id: 'e1', name: 'Thing', type: 'class', attributes: [], operations: [] },
          { id: 'e2', name: 'Datastream', type: 'class', attributes: [attribute('a1', 'name')], operations: [] },
        ],
        [composition('e2', 'e1', '1..*', 'datastreams')],
      ),
    )
  })

  it('reads an enumeration as the type of a part', () => {
    expectSameModel(
      diagram(
        [
          { id: 'e1', name: 'Station', type: 'class', attributes: [], operations: [] },
          {
            id: 'e2',
            name: 'Quality',
            type: 'enumeration',
            literals: [
              { id: 'l1', name: 'good' },
              { id: 'l2', name: 'bad' },
            ],
          },
        ],
        [composition('e2', 'e1', '1..1')],
      ),
    )
  })

  it('reads inheritance of a root that inherits', () => {
    expectSameModel(
      diagram(
        [
          { id: 'e1', name: 'Reading', type: 'class', attributes: [attribute('a1', 'unit')], operations: [] },
          { id: 'e2', name: 'Measurement', type: 'class', attributes: [attribute('a2', 'result')], operations: [] },
        ],
        [inheritance('e1', 'e2')],
      ),
    )
  })

  it('reads inheritance of a part', () => {
    expectSameModel(
      diagram(
        [
          { id: 'e1', name: 'Station', type: 'class', attributes: [], operations: [] },
          { id: 'e2', name: 'Reading', type: 'class', attributes: [attribute('a1', 'unit')], operations: [] },
          { id: 'e3', name: 'Measurement', type: 'class', attributes: [attribute('a2', 'result')], operations: [] },
        ],
        [composition('e2', 'e1', '1..*', 'readings'), inheritance('e2', 'e3')],
      ),
    )
  })

  it('marks the member that the document copies as the root', () => {
    const { imported } = importServed(
      diagram(
        [
          { id: 'e1', name: 'Station', type: 'class', attributes: [attribute('a1', 'code')], operations: [] },
          { id: 'e2', name: 'Reading', type: 'class', attributes: [attribute('a2', 'value')], operations: [] },
        ],
        [composition('e2', 'e1', '1..1')],
      ),
    )

    const root = imported.nodes.find(candidate => candidate.data.element.id === imported.rootElementId)

    expect(root?.data.element.name).toBe('Station')
  })

  it('keeps the member key of the root', () => {
    const { imported } = importServed(
      diagram([{ id: 'e1', name: 'Station', type: 'class', attributes: [attribute('a1', 'code')], operations: [] }]),
    )

    expect(imported.keyByElementId.get(imported.rootElementId as string)).toBe('Station')
  })

  it('reads a served root with one part as two classes', () => {
    const { nodes, rootElementId, keyByElementId } = importFromJsonSchema(servedRootWithPart)

    expect(nodes.map(candidate => candidate.data.element.name)).toEqual(['NeueKlasse', 'NeueKlasse2'])
    expect(keyByElementId.get(rootElementId as string)).toBe('NeueKlasse')
  })

  it('matches the root when the document inlines a parent that the member references', () => {
    const base = { $id: 'urn:base', type: 'object', title: 'Base', properties: { id: { type: 'string' } } }
    const own = { type: 'object', properties: { unit: { type: 'string' } } }
    const document = {
      title: 'Struct',
      allOf: [base, own],
      $defs: { Reading: { $id: 'urn:reading', title: 'Reading', allOf: [{ $ref: 'urn:base' }, own] }, Base: base },
    }

    const { nodes, edges, rootElementId, keyByElementId } = importFromJsonSchema(document)

    expect(nodes).toHaveLength(2)
    expect(edges.map(edge => edge.type)).toEqual(['inheritance'])
    expect(keyByElementId.get(rootElementId as string)).toBe('Reading')
  })

  it('reads the form that references classes by their URN', () => {
    const document = {
      title: 'Struct',
      $ref: 'urn:test:element:Station',
      $defs: {
        Station: {
          $id: 'urn:test:element:Station',
          title: 'Station',
          type: 'object',
          properties: { reading: { $ref: 'urn:test:element:Reading' } },
        },
        Reading: {
          $id: 'urn:test:element:Reading',
          title: 'Reading',
          allOf: [
            { $ref: 'urn:test:element:Measurement' },
            { type: 'object', properties: { unit: { type: 'string' } } },
          ],
        },
        Measurement: {
          $id: 'urn:test:element:Measurement',
          title: 'Measurement',
          type: 'object',
          properties: { result: { type: 'number' } },
        },
      },
    }

    const { nodes, edges, rootElementId, keyByElementId } = importFromJsonSchema(document)

    expect(nodes).toHaveLength(3)
    expect(edges.map(edge => edge.type).sort()).toEqual(['composition', 'inheritance'])
    expect(keyByElementId.get(rootElementId as string)).toBe('Station')
  })

  describe('classes of equal content', () => {
    const member = (id: string) => ({ $id: id, type: 'object', properties: { name: { type: 'string' } } })
    const rootKeyOfDocument = (document: JsonSchemaObject): string | undefined => {
      const { rootElementId, keyByElementId } = importFromJsonSchema(document)
      return rootElementId ? keyByElementId.get(rootElementId) : undefined
    }

    it('takes the first one as the root', () => {
      const document = {
        title: 'Struct',
        properties: { name: { type: 'string' } },
        $defs: { A: member('urn:a'), B: member('urn:b') },
      }

      expect(rootKeyOfDocument(document)).toBe('A')
      expect(importFromJsonSchema(document).nodes).toHaveLength(2)
    })

    it('does not take one that another class references', () => {
      const document = {
        title: 'Struct',
        properties: { name: { type: 'string' } },
        $defs: {
          A: member('urn:a'),
          B: member('urn:b'),
          C: { $id: 'urn:c', type: 'object', properties: { owner: member('urn:a'), other: { type: 'string' } } },
        },
      }

      expect(rootKeyOfDocument(document)).toBe('B')
      expect(importFromJsonSchema(document).nodes).toHaveLength(3)
    })

    it('takes a class that references itself as the root', () => {
      const node = {
        $id: 'urn:node',
        type: 'object',
        properties: { children: { type: 'array', items: { $id: 'urn:node', type: 'object' } } },
      }
      const document = { title: 'Struct', properties: node.properties, $defs: { Node: node } }

      const { nodes, rootElementId, keyByElementId } = importFromJsonSchema(document)

      expect(nodes).toHaveLength(1)
      expect(keyByElementId.get(rootElementId as string)).toBe('Node')
    })

    it('does not take an enumeration', () => {
      const document = {
        title: 'Struct',
        properties: {},
        $defs: { Quality: { $id: 'urn:q', enum: ['good'] }, Empty: { $id: 'urn:e', type: 'object', properties: {} } },
      }

      expect(rootKeyOfDocument(document)).toBe('Empty')
    })
  })

  it('still lifts an inline object whose id is no member', () => {
    const document = {
      title: 'Struct',
      $ref: '#/$defs/Station',
      $defs: {
        Station: {
          type: 'object',
          properties: { site: { $id: 'urn:other', type: 'object', properties: { name: { type: 'string' } } } },
        },
      },
    }

    expect(importFromJsonSchema(document).nodes).toHaveLength(2)
  })

  it('still builds a class from a document that no member copies', () => {
    const document = {
      title: 'Record',
      properties: { name: { type: 'string' } },
      $defs: { Other: { $id: 'urn:o', type: 'object', properties: { size: { type: 'number' } } } },
    }

    expect(importFromJsonSchema(document).nodes).toHaveLength(2)
  })
})

describe('an attribute with more than one type', () => {
  const stationWith = (reading: JsonSchemaObject, required: string[] = []): JsonSchemaObject => ({
    $ref: '#/$defs/Station',
    $defs: {
      Station: {
        type: 'object',
        title: 'Station',
        properties: { reading },
        required,
      },
    },
  })
  const station = (anyOf: unknown): JsonSchemaObject => stationWith({ anyOf })

  /** The `reading` property after an import and a new export. */
  const reexportedReading = (document: JsonSchemaObject): JsonSchemaObject | undefined => {
    const exported = exportToJsonSchema(diagramFromJsonSchema(document, 'Station'))
    const definitions = Object.values(exported.$defs as Record<string, JsonSchemaObject>)
    const properties = definitions.map(definition => definition.properties as Record<string, JsonSchemaObject>)
    return properties.find(property => property?.reading)?.reading
  }

  const readingOf = (document: JsonSchemaObject) => {
    const element = importFromJsonSchema(document).nodes[0].data.element
    return element.type === 'class' ? element.attributes[0] : null
  }

  it('keeps the types through export and import, also in a list', () => {
    expectRoundTrip(
      diagram([
        {
          id: 'e1',
          name: 'Observation',
          type: 'class',
          attributes: [
            {
              id: 'a1',
              name: 'result',
              type: 'String',
              additionalTypes: ['Integer', 'Boolean', 'Number'],
              multiplicity: '1..1',
            },
            { id: 'a2', name: 'samples', type: 'Number', additionalTypes: ['DateTime'], multiplicity: '*' },
          ],
          operations: [],
        },
      ]),
    )
  })

  it('reads an anyOf of primitive types as the first type and its additional types', () => {
    const reading = readingOf(
      station([{ type: 'number' }, { type: 'string', format: 'date-time' }, { type: 'boolean' }]),
    )

    expect(reading?.type).toBe('Number')
    expect(reading?.additionalTypes).toEqual(['DateTime', 'Boolean'])
  })

  it('reads a geometry branch as a type and its crs as the crs of the attribute', () => {
    const reading = readingOf(
      station([{ type: 'string' }, { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:25832' }]),
    )

    expect(reading?.type).toBe('String')
    expect(reading?.additionalTypes).toEqual(['Point'])
    expect(reading?.meta).toEqual({ gisInfo: { crs: 'EPSG:25832' } })
  })

  it('does not keep the anyOf as a keyword of its own, so a later change to one type drops it', () => {
    const reading = readingOf(station([{ type: 'number' }, { type: 'string' }]))

    expect(reading?.meta?.schemaKeywords).toBeUndefined()
  })

  it('reads an anyOf with only one distinct type as a plain attribute', () => {
    const reading = readingOf(station([{ type: 'integer' }, { type: 'integer' }]))

    expect(reading?.type).toBe('Integer')
    expect(reading?.additionalTypes).toBeUndefined()
  })

  it('drops a null branch and reads the other types, and a null branch makes a single value optional', () => {
    const reading = importFromJsonSchema(stationWith({ anyOf: [{ type: 'number' }, { type: 'null' }] }, ['reading']))
      .nodes[0].data.element

    expect(reading.type === 'class' ? reading.attributes[0] : null).toMatchObject({
      type: 'Number',
      multiplicity: '0..1',
    })
  })

  it.each([
    ['one type and null', [{ type: 'number' }, { type: 'null' }]],
    ['one type two times', [{ type: 'number' }, { type: 'number' }]],
  ])('does not keep an anyOf of %s, so the export writes one type', (_, anyOf) => {
    expect(readingOf(station(anyOf))?.meta?.schemaKeywords).toBeUndefined()
    expect(reexportedReading(station(anyOf))).toEqual({ type: 'number' })
  })

  it('does not keep an anyOf of one type and null inside the items of a list', () => {
    const document = stationWith({ type: 'array', items: { anyOf: [{ type: 'number' }, { type: 'null' }] } })

    expect(readingOf(document)?.meta?.itemSchemaKeywords).toBeUndefined()
    expect(reexportedReading(document)).toEqual({ type: 'array', items: { type: 'number' } })
  })

  it('keeps a "string" type next to an anyOf that it cannot read, so the schema is not looser', () => {
    const anyOf = [{ format: 'email' }, { format: 'uri' }]

    expect(reexportedReading(stationWith({ type: 'string', anyOf }))).toEqual({ type: 'string', anyOf })
    expect(reexportedReading(stationWith({ type: 'array', items: { type: 'string', anyOf } }))).toEqual({
      type: 'array',
      items: { type: 'string', anyOf },
    })
  })

  it('reads an anyOf of several types and null as an attribute with more than one type', () => {
    const reading = readingOf(station([{ type: 'number' }, { type: 'string' }, { type: 'null' }]))

    expect(reading?.type).toBe('Number')
    expect(reading?.additionalTypes).toEqual(['String'])
    expect(reading?.meta?.schemaKeywords).toBeUndefined()
  })

  it('reads the shape an earlier export wrote, a "string" type next to the anyOf', () => {
    const reading = readingOf(stationWith({ type: 'string', anyOf: [{ type: 'integer' }, { type: 'boolean' }] }))

    expect(reading?.type).toBe('Integer')
    expect(reading?.additionalTypes).toEqual(['Boolean'])
    expect(reading?.meta?.schemaKeywords).toBeUndefined()
  })

  it.each([
    [
      'a branch with more keywords',
      [
        { type: 'number', minimum: 0 },
        { type: 'string', maxLength: 10 },
      ],
    ],
    ['a branch with a description', [{ type: 'number', description: 'Value' }, { type: 'string' }]],
    ['a format the editor does not write in a branch', [{ type: 'string', format: 'email' }, { type: 'number' }]],
    ['an object branch', [{ type: 'string' }, { type: 'object' }]],
    ['an array branch', [{ type: 'string' }, { type: 'array', items: { type: 'string' } }]],
    ['a GeoJSON branch that is no geometry', [{ type: 'string' }, { $ref: 'https://geojson.org/schema/Feature.json' }]],
    ['a branch without a type', [{ type: 'string' }, {}]],
    ['only a null branch', [{ type: 'null' }]],
    ['an empty anyOf', []],
    [
      'geometries with different CRS',
      [
        { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:4326' },
        { $ref: 'https://geojson.org/schema/Polygon.json', crs: 'EPSG:25832' },
      ],
    ],
  ])('keeps %s unchanged as a keyword of a String attribute', (_, anyOf) => {
    const reading = readingOf(station(anyOf))

    expect(reading?.type).toBe('String')
    expect(reading?.additionalTypes).toBeUndefined()
    expect(reading?.meta?.schemaKeywords).toEqual({ anyOf })
    // No "string" type next to it: the kept anyOf alone says which values are allowed.
    expect(reexportedReading(station(anyOf))).toEqual({ anyOf })
  })

  it('keeps an anyOf that it cannot read inside the items of a list', () => {
    const anyOf = [{ type: 'number', minimum: 0 }, { type: 'string' }]
    const document = stationWith({ type: 'array', items: { anyOf } })

    expect(readingOf(document)?.meta?.itemSchemaKeywords).toEqual({ anyOf })
    expect(reexportedReading(document)).toEqual({ type: 'array', items: { anyOf } })
  })

  it('keeps a format next to an anyOf that it reads', () => {
    const document = stationWith({ anyOf: [{ type: 'number' }, { type: 'string' }], format: 'uri' })

    const reading = readingOf(document)

    expect(reading?.format).toBeUndefined()
    expect(reading?.meta?.schemaKeywords).toEqual({ format: 'uri' })
    expect(reexportedReading(document)).toEqual({ anyOf: [{ type: 'number' }, { type: 'string' }], format: 'uri' })
  })

  it('keeps an anyOf that is not a list as a keyword', () => {
    expect(readingOf(station({ type: 'string' }))?.meta?.schemaKeywords).toEqual({ anyOf: { type: 'string' } })
  })

  it('opens a stored version with a nullable anyOf instead of an empty canvas', () => {
    const imported = diagramFromJsonSchema(stationWith({ anyOf: [{ type: 'number' }, { type: 'null' }] }), 'Station')

    expect(imported.nodes).toHaveLength(1)
  })
})

describe('rootClassKeyOf', () => {
  const testClass = {
    $id: 'urn:core:platform:civitas:element:common:9b17305a-51da-89c4-b518-c1e6609eb23a',
    type: 'object',
    title: 'TestClass',
    required: ['attribut'],
    properties: { attribut: { type: 'string' } },
  }

  it('finds the class that the served root copies, whatever the title of the Data structure', () => {
    const model = {
      $id: 'urn:core:platform:civitas:datastructure:common:8483e5ea-ebe5-4f23-afb6-61e494977d97',
      type: 'object',
      title: 'TitleTest',
      required: ['attribut'],
      properties: { attribut: { type: 'string' } },
      $defs: { TestClass: testClass },
    }
    expect(rootClassKeyOf(model)).toBe('TestClass')
  })

  it('follows a root $ref and a wrapper root', () => {
    expect(rootClassKeyOf({ $ref: '#/$defs/TestClass', $defs: { TestClass: testClass } })).toBe('TestClass')
    expect(
      rootClassKeyOf({
        title: 'Wrapper',
        properties: { item: { $ref: '#/$defs/TestClass' } },
        $defs: { TestClass: testClass },
      }),
    ).toBe('TestClass')
  })

  it('finds the copied class also when another class refers back to it', () => {
    const station = {
      type: 'object',
      title: 'Station',
      properties: { name: { type: 'string' }, sensors: { type: 'array', items: { $ref: '#/$defs/Sensor' } } },
    }
    const sensor = {
      type: 'object',
      title: 'Sensor',
      properties: { value: { type: 'number' }, station: { $ref: '#/$defs/Station' } },
    }
    const model = { title: 'Messnetz', properties: station.properties, $defs: { Station: station, Sensor: sensor } }
    expect(rootClassKeyOf(model)).toBe('Station')
  })

  it('finds no class for a flat root that copies none', () => {
    expect(rootClassKeyOf({ title: 'Flat', type: 'object', properties: { value: { type: 'number' } } })).toBeNull()
    expect(
      rootClassKeyOf({ title: 'Flat', properties: { value: { type: 'number' } }, $defs: { TestClass: testClass } }),
    ).toBeNull()
  })

  it('finds no class for a reference to a missing class', () => {
    expect(rootClassKeyOf({ $ref: '#/$defs/Missing', $defs: {} })).toBeNull()
  })
})
