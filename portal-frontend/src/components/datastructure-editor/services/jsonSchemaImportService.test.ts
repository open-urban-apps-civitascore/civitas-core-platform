import { describe, expect, it } from 'vitest'

import type { DatastructureDiagram, DatastructureNode } from '../types/diagram'
import type { DatastructureElement } from '../types/elements'
import { exportToJsonSchema } from './jsonSchemaExportService'
import { diagramFromJsonSchema, importFromJsonSchema, SchemaImportError } from './jsonSchemaImportService'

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

  it('sets the saved viewport', () => {
    const styles = { viewport: { x: 1, y: 2, zoom: 0.5 }, nodePositions: {} }

    expect(diagramFromJsonSchema(document, undefined, styles).viewport).toEqual({ x: 1, y: 2, zoom: 0.5 })
  })

  it('sets no viewport without styles', () => {
    expect(diagramFromJsonSchema(document).viewport).toBeUndefined()
  })
})
