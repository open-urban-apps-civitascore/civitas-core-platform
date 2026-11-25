import type { Connection } from '@xyflow/react'
import { describe, expect, it } from 'vitest'

import type { DatastructureDiagram, DatastructureNode } from '../types/diagram'
import type { DatastructureElement, ElementType } from '../types/elements'
import { classifyStructuralEdge } from './containment'
import {
  canRetypeEdge,
  canReverseEdge,
  diagramReducer,
  getOutgoingRelationships,
  isRelationshipAllowedBetween,
  newNodePosition,
  validateRelationshipConnection,
  withSideHandles,
} from './diagramService'

const node = (id: string, name: string, isRoot?: boolean): DatastructureNode =>
  ({
    id,
    type: 'class',
    position: { x: 0, y: 0 },
    data: {
      element: { id: `elem-${id}`, name, type: 'class', attributes: [], operations: [], ...(isRoot ? { isRoot } : {}) },
      label: name,
    },
  }) as unknown as DatastructureNode

const diagram = (nodes: DatastructureNode[]): DatastructureDiagram =>
  ({
    id: 'd1',
    name: 'D',
    nodes,
    edges: [],
    lastModified: new Date(0),
    isDirty: false,
  }) as unknown as DatastructureDiagram

const rootFlags = (d: DatastructureDiagram): (boolean | undefined)[] => d.nodes.map(n => n.data.element.isRoot)

// A node whose id is its element's id, the way createDatastructureNode builds it: connections carry node ids
// and the containment rules read them as element ids, so the two must be the same value.
const typedNode = (id: string, type: ElementType): DatastructureNode =>
  ({
    id,
    type,
    position: { x: 0, y: 0 },
    data: {
      element:
        type === 'enumeration'
          ? { id, name: id, type, literals: [{ id: `${id}-lit`, name: 'GOOD', value: 'GOOD' }] }
          : { id, name: id, type, attributes: [], operations: [] },
      label: id,
    },
  }) as unknown as DatastructureNode

const connect = (source: string, target: string): Connection =>
  ({ source, target, sourceHandle: null, targetHandle: null }) as Connection

describe('diagramReducer SET_ROOT_NODE', () => {
  it('flags the target node and clears every other flag in one action', () => {
    const state = diagram([node('a', 'Alpha', true), node('b', 'Beta')])

    const next = diagramReducer(state, { type: 'SET_ROOT_NODE', payload: { id: 'b' } })

    expect(rootFlags(next)).toEqual([undefined, true])
    expect(next.isDirty).toBe(true)
  })

  it('clears the designation entirely for id null', () => {
    const state = diagram([node('a', 'Alpha', true), node('b', 'Beta')])

    const next = diagramReducer(state, { type: 'SET_ROOT_NODE', payload: { id: null } })

    expect(rootFlags(next)).toEqual([undefined, undefined])
  })

  it('keeps untouched nodes referentially identical', () => {
    const state = diagram([node('a', 'Alpha'), node('b', 'Beta')])

    const next = diagramReducer(state, { type: 'SET_ROOT_NODE', payload: { id: 'a' } })

    expect(next.nodes[1]).toBe(state.nodes[1])
    expect((next.nodes[0].data.element as DatastructureElement).isRoot).toBe(true)
  })
})

describe('validateRelationshipConnection composition/aggregation direction', () => {
  const state = diagram([
    typedNode('Whole', 'class'),
    typedNode('AbstractWhole', 'abstractClass'),
    typedNode('Quality', 'enumeration'),
    typedNode('Contract', 'interface'),
  ])

  it('accepts an enumeration as the part, drawn towards the owning class', () => {
    expect(validateRelationshipConnection(state, connect('Quality', 'Whole'), 'composition')).toBe(true)
    expect(validateRelationshipConnection(state, connect('Quality', 'AbstractWhole'), 'composition')).toBe(true)
  })

  it('rejects the reverse direction — an enumeration owns nothing', () => {
    expect(validateRelationshipConnection(state, connect('Whole', 'Quality'), 'composition')).toBe(false)
  })

  it('rejects an interface as the whole', () => {
    expect(validateRelationshipConnection(state, connect('Quality', 'Contract'), 'composition')).toBe(false)
  })

  it('applies the same direction to aggregation', () => {
    expect(validateRelationshipConnection(state, connect('Quality', 'Whole'), 'aggregation')).toBe(true)
    expect(validateRelationshipConnection(state, connect('Whole', 'Quality'), 'aggregation')).toBe(false)
  })

  // The regression this guards: the validation used to require the *source* to be the class, which
  // put the diamond — and therefore the container — on the enumeration, leaving the diagram without
  // a resolvable root and the persisted model null.
  it('agrees with containment on which side is the container', () => {
    const accepted = connect('Quality', 'Whole')
    expect(validateRelationshipConnection(state, accepted, 'composition')).toBe(true)

    const containment = classifyStructuralEdge({
      id: 'r1',
      type: 'composition',
      source: accepted.source,
      target: accepted.target,
    })

    expect(containment).toEqual(expect.objectContaining({ containerId: 'Whole', partId: 'Quality' }))
  })
})

describe('a relation of an element to itself', () => {
  const state = diagram([typedNode('Folder', 'class'), typedNode('Quality', 'enumeration')])
  const selfEdge = (type: string) =>
    ({
      id: 'e1',
      source: 'Folder',
      target: 'Folder',
      data: { relationship: { id: 'r1', type, source: 'Folder', target: 'Folder' } },
    }) as unknown as DatastructureDiagram['edges'][number]

  it('is allowed as composition of a class', () => {
    expect(validateRelationshipConnection(state, connect('Folder', 'Folder'), 'composition')).toBe(true)
  })

  it.each(['inheritance', 'association', 'aggregation'])('is not allowed as %s', type => {
    expect(validateRelationshipConnection(state, connect('Folder', 'Folder'), type)).toBe(false)
  })

  it('is not allowed for an enumeration', () => {
    expect(validateRelationshipConnection(state, connect('Quality', 'Quality'), 'composition')).toBe(false)
  })

  it('is allowed only once per element', () => {
    const withSelfComposition = { ...state, edges: [selfEdge('composition')] }

    expect(validateRelationshipConnection(withSelfComposition, connect('Folder', 'Folder'), 'composition')).toBe(false)
  })

  it('cannot be reversed', () => {
    expect(canReverseEdge(state, selfEdge('composition'))).toBe(false)
  })
})

describe('a relation that would duplicate another one', () => {
  const edgeBetween = (id: string, source: string, target: string, type = 'composition') =>
    ({
      id,
      source,
      target,
      data: { relationship: { id: `r-${id}`, type, source, target } },
    }) as unknown as DatastructureDiagram['edges'][number]
  // Station contains Sensor, and Sensor contains Station.
  const state = {
    ...diagram([typedNode('Station', 'class'), typedNode('Sensor', 'class')]),
    edges: [edgeBetween('e1', 'Sensor', 'Station'), edgeBetween('e2', 'Station', 'Sensor')],
  }

  it('cannot be swapped onto the other one', () => {
    expect(canReverseEdge(state, state.edges[1])).toBe(false)
  })

  it('can be swapped when no other relation runs that way', () => {
    const single = { ...state, edges: [state.edges[1]] }

    expect(canReverseEdge(single, state.edges[1])).toBe(true)
  })

  it('cannot get a type that reverses it onto the other one', () => {
    const inheritance = edgeBetween('e3', 'Station', 'Sensor', 'inheritance')
    const withInheritance = { ...state, edges: [state.edges[0], inheritance] }

    expect(canRetypeEdge(withInheritance, inheritance, 'composition')).toBe(false)
  })

  it('can get a type that reverses it when no other relation runs that way', () => {
    const inheritance = edgeBetween('e3', 'Station', 'Sensor', 'inheritance')

    expect(canRetypeEdge({ ...state, edges: [inheritance] }, inheritance, 'composition')).toBe(true)
  })
})

describe('isRelationshipAllowedBetween', () => {
  it('allows an enumeration as a composition part but never as a subclass or superclass', () => {
    expect(isRelationshipAllowedBetween('enumeration', 'class', 'composition')).toBe(true)
    expect(isRelationshipAllowedBetween('enumeration', 'class', 'inheritance')).toBe(false)
    expect(isRelationshipAllowedBetween('class', 'enumeration', 'inheritance')).toBe(false)
  })

  it('answers without any diagram state, so retyping an existing edge is not read as a duplicate', () => {
    const state = {
      ...diagram([typedNode('Quality', 'enumeration'), typedNode('Whole', 'class')]),
      edges: [{ id: 'e1', source: 'Quality', target: 'Whole' }],
    } as unknown as DatastructureDiagram
    const existing = connect('Quality', 'Whole')

    // Both calls describe the same pair; only the first one sees the edge and rejects it.
    expect(validateRelationshipConnection(state, existing, 'composition')).toBe(false)
    expect(isRelationshipAllowedBetween('enumeration', 'class', 'composition')).toBe(true)
  })
})

describe('diagramReducer — MERGE_STRUCTURE', () => {
  it('adds the loaded classes, their relations and the pins in one action', () => {
    const existing = diagram([node('n1', 'Dataset', true)])
    const loaded = node('n2', 'Thing')
    const edge = {
      id: 'e1',
      source: 'n2',
      target: 'n1',
      type: 'composition',
      data: { relationship: { id: 'r1', type: 'composition', source: 'n2', target: 'n1' } },
    } as unknown as DatastructureDiagram['edges'][number]
    const pins = [
      {
        urn: 'urn:core:platform:civitas:datastructure:frost:68606c30-9a4a-8774-b59a-63ccfb3a0c98:1.0.0',
        name: 'Things',
      },
    ]

    const merged = diagramReducer(existing, {
      type: 'MERGE_STRUCTURE',
      payload: { nodes: [loaded], edges: [edge], importedStructures: pins },
    })

    // One action, because the provider recomputes every dispatch from the diagram of the current
    // render — a second action in the same handler would drop what this one added.
    expect(merged.nodes).toHaveLength(2)
    expect(merged.edges).toHaveLength(1)
    expect(merged.edges[0]).toMatchObject({ sourceHandle: 'left', targetHandle: 'right' })
    expect(merged.importedStructures).toEqual(pins)
    // The change is the modeller's to save.
    expect(merged.isDirty).toBe(true)
  })

  it('leaves the existing root designation alone', () => {
    const existing = diagram([node('n1', 'Dataset', true)])

    const merged = diagramReducer(existing, {
      type: 'MERGE_STRUCTURE',
      payload: { nodes: [node('n2', 'Thing')], edges: [], importedStructures: [] },
    })

    expect(rootFlags(merged)).toEqual([true, undefined])
  })
})

describe('withSideHandles', () => {
  const edgeWith = (handles: { sourceHandle?: string; targetHandle?: string }) =>
    ({
      id: 'e1',
      source: 'n2',
      target: 'n1',
      type: 'composition',
      ...handles,
      data: { relationship: { id: 'r1', type: 'composition', source: 'n2', target: 'n1' } },
    }) as unknown as DatastructureDiagram['edges'][number]

  it.each([
    [{}],
    [{ sourceHandle: 'universal', targetHandle: 'universal' }],
    [{ sourceHandle: 'left', targetHandle: 'universal' }],
  ])('runs an edge without side handles from the right of its target to the left of its source (%o)', handles => {
    const result = withSideHandles({ ...diagram([]), edges: [edgeWith(handles)] })

    expect(result.edges[0]).toMatchObject({ sourceHandle: 'left', targetHandle: 'right' })
  })

  it('keeps the side handles an edge was drawn between', () => {
    const edge = edgeWith({ sourceHandle: 'right', targetHandle: 'left' })

    const result = withSideHandles({ ...diagram([]), edges: [edge] })

    expect(result.edges[0]).toBe(edge)
  })
})

describe('getOutgoingRelationships', () => {
  // A station contains sensors (the station is the container at the edge target), a sensor inherits
  // from a device.
  const relation = (id: string, type: string, source: string, target: string, roles: object = {}) =>
    ({ id, source, target, type, data: { relationship: { id, type, source, target, ...roles } } }) as never

  const network = {
    ...diagram([node('station', 'Station'), node('sensor', 'Sensor'), node('device', 'Device')]),
    edges: [
      relation('e1', 'composition', 'sensor', 'station', { sourceRole: 'sensors', targetRole: 'station' }),
      relation('e2', 'inheritance', 'sensor', 'device', { targetRole: 'ignored' }),
    ],
  }

  it('lists the parts of a container for a composition, with the role of the part', () => {
    expect(getOutgoingRelationships(network, 'station')).toEqual([
      { edgeId: 'e1', type: 'composition', targetId: 'sensor', targetName: 'Sensor', role: 'sensors' },
    ])
  })

  it('lists the base class for an inheritance and leaves out incoming compositions', () => {
    expect(getOutgoingRelationships(network, 'sensor')).toEqual([
      { edgeId: 'e2', type: 'inheritance', targetId: 'device', targetName: 'Device', role: 'ignored' },
    ])
  })

  it('is empty for an element with only incoming relationships', () => {
    expect(getOutgoingRelationships(network, 'device')).toEqual([])
  })
})

describe('newNodePosition', () => {
  const at = (x: number, y: number) => ({ ...node('n', 'N'), position: { x, y } })

  it('centres a new node on the point', () => {
    expect(newNodePosition([], { x: 400, y: 300 })).toEqual({ x: 325, y: 260 })
  })

  it('moves a new node down and right while another node starts at that place', () => {
    expect(newNodePosition([at(325, 260), at(355, 290)], { x: 400, y: 300 })).toEqual({ x: 385, y: 320 })
  })

  it('keeps the place when the other nodes start elsewhere', () => {
    expect(newNodePosition([at(0, 0)], { x: 400, y: 300 })).toEqual({ x: 325, y: 260 })
  })
})
