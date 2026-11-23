import { describe, expect, it } from 'vitest'

import type { DatastructureDiagram } from '../types/diagram'
import { buildDatastructureModelPayload } from './modelUploadService'

const createTestDiagram = (overrides?: Partial<DatastructureDiagram>): DatastructureDiagram => ({
  id: 'diagram-1',
  name: 'Test Diagram',
  nodes: [
    {
      id: 'node-1',
      type: 'class',
      position: { x: 100, y: 200 },
      data: {
        element: {
          id: 'elem-1',
          name: 'MyClass',
          type: 'class',
          attributes: [],
          operations: [],
        },
        label: 'MyClass',
      },
    },
    {
      id: 'node-2',
      type: 'class',
      position: { x: 400, y: 100 },
      data: {
        element: {
          id: 'elem-2',
          name: 'MyPart',
          type: 'class',
          attributes: [],
          operations: [],
        },
        label: 'MyPart',
      },
    },
  ],
  edges: [
    // Composition with MyClass as the container (edge target) — MyClass stays the root.
    {
      id: 'edge-1',
      type: 'composition',
      source: 'node-2',
      target: 'node-1',
      data: {
        relationship: {
          id: 'rel-1',
          type: 'composition',
          source: 'elem-2',
          target: 'elem-1',
        },
        label: '',
        isSelected: false,
        isDirty: false,
      },
    },
  ],
  lastModified: new Date('2026-01-01'),
  isDirty: false,
  ...overrides,
})

describe('buildDatastructureModelPayload', () => {
  it('should include the diagram name', () => {
    const diagram = createTestDiagram()
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.name).toBe('Test Diagram')
  })

  it('should key the node positions by the $defs member key', () => {
    const diagram = createTestDiagram()
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.styles.nodePositions).toEqual({
      MyClass: { x: 100, y: 200 },
      MyPart: { x: 400, y: 100 },
    })
    expect(Object.keys(payload.model.$defs as Record<string, unknown>)).toEqual(['MyClass', 'MyPart'])
  })

  it('should key the positions of two elements with the same name like the model does', () => {
    const [first, second] = createTestDiagram().nodes
    const diagram = createTestDiagram({
      nodes: [
        { ...first, data: { ...first.data, element: { ...first.data.element, name: 'Same', isRoot: true } } },
        { ...second, data: { ...second.data, element: { ...second.data.element, name: 'Same' } } },
      ],
      edges: [],
    })
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.styles.nodePositions).toEqual({
      Same: { x: 100, y: 200 },
      Same_1: { x: 400, y: 100 },
    })
    expect(Object.keys(payload.model.$defs as Record<string, unknown>)).toEqual(['Same', 'Same_1'])
  })

  it('should hold only the viewport and the positions in the styles', () => {
    const payload = buildDatastructureModelPayload(createTestDiagram({ viewport: { x: 1, y: 2, zoom: 3 } }))

    expect(Object.keys(payload.styles).sort()).toEqual(['nodePositions', 'viewport'])
  })

  it('should give no position to a node without an element', () => {
    const [first, second] = createTestDiagram().nodes
    const withoutElement = { ...second, data: { label: 'Empty' } } as unknown as typeof second
    const diagram = createTestDiagram({ nodes: [first, withoutElement], edges: [] })

    expect(buildDatastructureModelPayload(diagram).styles.nodePositions).toEqual({ MyClass: { x: 100, y: 200 } })
  })

  it('should include viewport in styles when present', () => {
    const diagram = createTestDiagram({ viewport: { x: 10, y: 20, zoom: 1.5 } })
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.styles.viewport).toEqual({ x: 10, y: 20, zoom: 1.5 })
  })

  it('should have undefined viewport when not set', () => {
    const diagram = createTestDiagram()
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.styles.viewport).toBeUndefined()
  })

  it('should produce a JSON Schema object in the model field', () => {
    const diagram = createTestDiagram()
    const payload = buildDatastructureModelPayload(diagram)

    expect(typeof payload.model).toBe('object')
    expect(payload.model.$schema).toBe('https://json-schema.org/draft/2020-12/schema')
    // A DataStructure is a $defs library (no inline root shape): every class is a $defs member, and
    // the root class MyClass is designated by a top-level $ref (a local #/$defs/ pointer without a
    // model URN). Model Forge splits the members into Elements on ingest.
    expect(payload.model.title).toBe('Test Diagram')
    expect(payload.model.type).toBeUndefined()
    expect(payload.model.$ref).toBe('#/$defs/MyClass')
    expect((payload.model.$defs as Record<string, unknown>).MyClass).toBeDefined()
  })

  it('should handle an empty diagram', () => {
    const diagram = createTestDiagram({ nodes: [], edges: [] })
    const payload = buildDatastructureModelPayload(diagram)

    expect(payload.name).toBe('Test Diagram')
    expect(payload.styles.nodePositions).toEqual({})
    // An empty diagram yields a library with no members and no root.
    expect(payload.model.type).toBeUndefined()
    expect(payload.model.$defs).toBeUndefined()
    expect(payload.model.$ref).toBeUndefined()
  })
})
