import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import { DatastructureDiagramSchema } from './diagramSchema'

const getFixturePath = () => resolve(__dirname, '__fixtures__/nestedDatastructureExample.json')

describe('diagramSchema', () => {
  it('validates the fixture styles from nested datastructure example as valid', () => {
    const fixtureContent = JSON.parse(readFileSync(getFixturePath(), 'utf-8'))
    const styles = fixtureContent.styles

    const result = DatastructureDiagramSchema.safeParse(styles)
    expect(result.success).toBe(true)
    if (!result.success) return

    expect(result.data.nodes).toHaveLength(2)
    expect(result.data.edges).toHaveLength(1)
  })

  it('validates a minimal valid diagram', () => {
    const minimalDiagram = {
      id: 'diagram-1',
      name: 'Minimal',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 10, y: 20 },
          data: {
            element: {
              id: 'node-1',
              name: 'MyClass',
              type: 'class',
              attributes: [],
              operations: [],
            },
            label: 'MyClass',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(minimalDiagram)
    expect(result.success).toBe(true)
  })

  it('keeps the pins of the structures the diagram was built from', () => {
    const pins = [
      {
        urn: 'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
        name: 'ThingTree',
      },
    ]
    const diagram = {
      id: 'diagram-1',
      name: 'Loaded',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: {
              id: 'node-1',
              name: 'Observation',
              type: 'class',
              attributes: [{ id: 'a1', name: 'resultQuality', type: 'String', multiplicity: '0..1' }],
              operations: [],
            },
            label: 'Observation',
          },
        },
      ],
      edges: [],
      importedStructures: pins,
    }

    const result = DatastructureDiagramSchema.safeParse(diagram)
    expect(result.success).toBe(true)
    if (!result.success) return
    expect(result.data.importedStructures).toEqual(pins)
  })

  it('reads the retired Json type of a stored diagram as String', () => {
    const diagram = {
      id: 'diagram-1',
      name: 'Stored',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: {
              id: 'node-1',
              name: 'Observation',
              type: 'class',
              attributes: [{ id: 'a1', name: 'resultQuality', type: 'Json', multiplicity: '0..1' }],
              operations: [
                {
                  id: 'o1',
                  name: 'quality',
                  returnType: 'Json',
                  parameters: [{ id: 'p1', name: 'raw', type: 'Json' }],
                },
              ],
            },
            label: 'Observation',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(diagram)
    expect(result.success).toBe(true)
    if (!result.success) return
    const element = result.data.nodes[0].data.element
    if (element.type !== 'class') throw new Error('expected a class')
    expect(element.attributes[0].type).toBe('String')
    expect(element.operations[0].returnType).toBe('String')
    expect(element.operations[0].parameters[0].type).toBe('String')
  })

  it('keeps the format and the kept JSON Schema keywords of an attribute', () => {
    const attribute = {
      id: 'a1',
      name: 'refSensors',
      type: 'String',
      format: 'uri',
      multiplicity: '0..*',
      meta: {
        schemaKeywords: { 'x-core-ngsi-type': 'Relationship' },
        itemSchemaKeywords: { description: 'A sensor' },
      },
    }
    const diagram = {
      id: 'diagram-1',
      name: 'Stored',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'ParkingSpot', type: 'class', attributes: [attribute], operations: [] },
            label: 'ParkingSpot',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(diagram)
    expect(result.success).toBe(true)
    if (!result.success) return
    const element = result.data.nodes[0].data.element
    if (element.type !== 'class') throw new Error('expected a class')
    expect(element.attributes[0]).toEqual(attribute)
  })

  it('still refuses a primitive type it does not know', () => {
    const diagram = {
      id: 'diagram-1',
      name: 'Stored',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: {
              id: 'node-1',
              name: 'Observation',
              type: 'class',
              attributes: [{ id: 'a1', name: 'when', type: 'Timestamp' }],
              operations: [],
            },
            label: 'Observation',
          },
        },
      ],
      edges: [],
    }

    expect(DatastructureDiagramSchema.safeParse(diagram).success).toBe(false)
  })

  it.each([
    'urn:core:platform:civitas:datastructure:frost:Things:k3j4h5g6f7:1.0.0',
    'urn:core:platform:civitas:datastructure:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd',
    'urn:core:platform:civitas:element:frost:9cc6ed95-0f8b-8ace-ab6e-83cdee87b3dd:1.0.0',
    '<img src=x onerror=alert(1)>',
  ])('refuses a diagram whose imported structure is not a pinned data structure URN: %s', urn => {
    const diagram = { id: 'diagram-1', name: 'Loaded', nodes: [], edges: [], importedStructures: [{ urn, name: 'X' }] }

    expect(DatastructureDiagramSchema.safeParse(diagram).success).toBe(false)
  })

  it('strips extra and transient react-flow fields from nodes and edges', () => {
    const diagramWithTransientFields = {
      id: 'diagram-1',
      name: 'WithTransients',
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 10, y: 20 },
          data: {
            element: {
              id: 'node-1',
              name: 'MyClass',
              type: 'class',
              attributes: [],
              operations: [],
            },
            label: 'MyClass',
            isSelected: true,
            isDirty: true,
          },
          measured: { width: 100, height: 80 },
          selected: true,
          dragging: false,
          style: { background: '#fff' },
          dragHandle: '.handle',
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(diagramWithTransientFields)
    expect(result.success).toBe(true)
    if (!result.success) return

    const parsedNode = result.data.nodes[0] as Record<string, unknown>
    expect(parsedNode.measured).toBeUndefined()
    expect(parsedNode.selected).toBeUndefined()
    expect(parsedNode.dragging).toBeUndefined()
    expect(parsedNode.style).toBeUndefined()
    expect(parsedNode.dragHandle).toBeUndefined()

    const parsedData = parsedNode.data as Record<string, unknown>
    expect(parsedData.isSelected).toBeUndefined()
    expect(parsedData.isDirty).toBeUndefined()
  })

  it('rejects an edge with a non-existent target node', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'class', attributes: [], operations: [] },
            label: 'A',
          },
        },
      ],
      edges: [
        {
          id: 'edge-1',
          type: 'association',
          source: 'node-1',
          target: 'missing-node',
        },
      ],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects an edge with a non-existent source node', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'class', attributes: [], operations: [] },
            label: 'A',
          },
        },
      ],
      edges: [
        {
          id: 'edge-1',
          type: 'association',
          source: 'missing-node',
          target: 'node-1',
        },
      ],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects an edge when relationship refers to non-existent nodes', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'class', attributes: [], operations: [] },
            label: 'A',
          },
        },
      ],
      edges: [
        {
          id: 'edge-1',
          type: 'association',
          source: 'node-1',
          target: 'node-1',
          data: {
            relationship: {
              id: 'rel-1',
              type: 'association',
              source: 'node-1',
              target: 'ghost-node',
            },
          },
        },
      ],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects a node when data.element.id does not match node.id', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-different', name: 'A', type: 'class', attributes: [], operations: [] },
            label: 'A',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects a node when data.element.type does not match node.type', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'interface', operations: [] },
            label: 'A',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects a diagram with more than one root element', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'class',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'class', isRoot: true, attributes: [], operations: [] },
            label: 'A',
          },
        },
        {
          id: 'node-2',
          type: 'class',
          position: { x: 100, y: 0 },
          data: {
            element: { id: 'node-2', name: 'B', type: 'class', isRoot: true, attributes: [], operations: [] },
            label: 'B',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects an invalid element type', () => {
    const invalidDiagram = {
      nodes: [
        {
          id: 'node-1',
          type: 'unknownType',
          position: { x: 0, y: 0 },
          data: {
            element: { id: 'node-1', name: 'A', type: 'unknownType' },
            label: 'A',
          },
        },
      ],
      edges: [],
    }

    const result = DatastructureDiagramSchema.safeParse(invalidDiagram)
    expect(result.success).toBe(false)
  })

  it('rejects non-object inputs', () => {
    expect(DatastructureDiagramSchema.safeParse(null).success).toBe(false)
    expect(DatastructureDiagramSchema.safeParse(undefined).success).toBe(false)
    expect(DatastructureDiagramSchema.safeParse('string').success).toBe(false)
    expect(DatastructureDiagramSchema.safeParse(123).success).toBe(false)
    expect(DatastructureDiagramSchema.safeParse([]).success).toBe(false)
  })
})
