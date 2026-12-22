import type { Edge, Node } from '@xyflow/react'
import { describe, expect, it } from 'vitest'

import type { TransformNodeData } from '@/components/node-editor/types'
import { CONTRACT_URIS, contractErrors, readContract } from '@/test-support/coreContracts'
import type { ContractOperation } from '@/test-support/mappingFixtures'
import { mappingFixtures, nestedFixtures, sourceTree as fixtureSourceTree } from '@/test-support/mappingFixtures'

import type { MappingConfig, SchemaTree, ValueNode } from './_types'
import {
  compileCanvas,
  decompileConfig,
  findUnconnectedTransformNodes,
  SOURCE_NODE_ID,
  TARGET_NODE_ID,
} from './compile'
import { concatInputPorts, mappingRegistry, transformDef } from './transforms'

const sourceTree: SchemaTree = {
  name: 'src',
  fields: [
    { path: '$.id', name: 'id', type: 'int', portType: 'scalar' },
    { path: '$.suffix', name: 'suffix', type: 'str', portType: 'scalar' },
    { path: '$.name', name: 'name', type: 'str', portType: 'scalar' },
    { path: '$.longitude', name: 'longitude', type: 'number', portType: 'scalar' },
    { path: '$.latitude', name: 'latitude', type: 'number', portType: 'scalar' },
  ],
}

const targetTree: SchemaTree = {
  name: 'tgt',
  fields: [
    { path: '$.title', name: 'title', type: 'str', portType: 'scalar' },
    { path: '$.fullCode', name: 'fullCode', type: 'str', portType: 'scalar' },
    { path: '$.geometry_column', name: 'geometry_column', type: 'Point', portType: 'geometry' },
  ],
}

const toStringDef = transformDef('toString')
const concat = transformDef('concat')

const nodes: Node[] = [
  { id: SOURCE_NODE_ID, type: 'mega', position: { x: 0, y: 0 }, data: { role: 'source', fields: sourceTree.fields } },
  { id: TARGET_NODE_ID, type: 'mega', position: { x: 700, y: 0 }, data: { role: 'target', fields: targetTree.fields } },
  {
    id: 'i',
    type: 'transform',
    position: { x: 300, y: 40 },
    data: { defType: 'toString', config: {}, inputs: toStringDef.inputs, outputs: toStringDef.outputs },
  },
  {
    id: 'c',
    type: 'transform',
    position: { x: 520, y: 80 },
    data: { defType: 'concat', config: { separator: '-' }, inputs: concatInputPorts(2), outputs: concat.outputs },
  },
]

const edges: Edge[] = [
  { id: 'e1', source: SOURCE_NODE_ID, sourceHandle: '$.name', target: TARGET_NODE_ID, targetHandle: '$.title' },
  { id: 'e2', source: SOURCE_NODE_ID, sourceHandle: '$.id', target: 'i', targetHandle: 'in' },
  { id: 'e3', source: 'i', sourceHandle: 'out', target: 'c', targetHandle: 'in0' },
  { id: 'e4', source: SOURCE_NODE_ID, sourceHandle: '$.suffix', target: 'c', targetHandle: 'in1' },
  { id: 'e5', source: 'c', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.fullCode' },
]

describe('mapping editor compile', () => {
  it('compiles a direct copy and a chained concat(toString)', () => {
    const { fields, positions } = compileCanvas(nodes, edges)
    expect(fields['$.title']).toBe('$.name')
    expect(fields['$.fullCode']).toEqual({
      op: 'concat',
      separator: '-',
      inputs: [{ op: 'toString', input: '$.id' }, '$.suffix'],
    })
    expect(Object.keys(positions).sort()).toEqual(['$.fullCode#concat', '$.fullCode#concat.0#toString'])
  })

  it('compiles a geoPoint node from longitude + latitude', () => {
    const geoPointDef = transformDef('geoPoint')

    const geoNodes: Node[] = [
      {
        id: SOURCE_NODE_ID,
        type: 'mega',
        position: { x: 0, y: 0 },
        data: { role: 'source', fields: sourceTree.fields },
      },
      {
        id: TARGET_NODE_ID,
        type: 'mega',
        position: { x: 700, y: 0 },
        data: { role: 'target', fields: targetTree.fields },
      },
      {
        id: 'gp',
        type: 'transform',
        position: { x: 350, y: 100 },
        data: { defType: 'geoPoint', config: {}, inputs: geoPointDef.inputs, outputs: geoPointDef.outputs },
      },
    ]

    const geoEdges: Edge[] = [
      { id: 'e1', source: SOURCE_NODE_ID, sourceHandle: '$.longitude', target: 'gp', targetHandle: 'lon' },
      { id: 'e2', source: SOURCE_NODE_ID, sourceHandle: '$.latitude', target: 'gp', targetHandle: 'lat' },
      { id: 'e3', source: 'gp', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.geometry_column' },
    ]

    const { fields } = compileCanvas(geoNodes, geoEdges)
    expect(fields['$.geometry_column']).toEqual({
      op: 'geoPoint',
      lon: '$.longitude',
      lat: '$.latitude',
    })
  })

  it('keeps geoPoint inputs positionally aligned when only latitude is wired', () => {
    const geoPointDef = transformDef('geoPoint')

    const geoNodes: Node[] = [
      {
        id: SOURCE_NODE_ID,
        type: 'mega',
        position: { x: 0, y: 0 },
        data: { role: 'source', fields: sourceTree.fields },
      },
      {
        id: TARGET_NODE_ID,
        type: 'mega',
        position: { x: 700, y: 0 },
        data: { role: 'target', fields: targetTree.fields },
      },
      {
        id: 'gp',
        type: 'transform',
        position: { x: 350, y: 100 },
        data: { defType: 'geoPoint', config: {}, inputs: geoPointDef.inputs, outputs: geoPointDef.outputs },
      },
    ]

    // Only the latitude port is connected; longitude is left empty.
    const geoEdges: Edge[] = [
      { id: 'e2', source: SOURCE_NODE_ID, sourceHandle: '$.latitude', target: 'gp', targetHandle: 'lat' },
      { id: 'e3', source: 'gp', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.geometry_column' },
    ]

    const { fields } = compileCanvas(geoNodes, geoEdges)
    expect(fields['$.geometry_column']).toEqual({ op: 'geoPoint', lon: '', lat: '$.latitude' })

    // Reopening the editor must keep the wire on the latitude port, not longitude.
    const config: MappingConfig = {
      $schema: 'https://civitasconnect.digital/core/mapping/v1',
      source: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000041:1.0.0',
      target: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000042:1.0.0',
      fields,
      positions: {},
    }
    const built = decompileConfig(config, sourceTree, targetTree)
    const gpEdge = built.edges.find(e => e.source === SOURCE_NODE_ID && e.sourceHandle === '$.latitude')
    expect(gpEdge?.targetHandle).toBe('lat')
  })

  it('keeps geoPoint inputs positionally aligned when only longitude is wired', () => {
    const geoPointDef = transformDef('geoPoint')

    const geoNodes: Node[] = [
      {
        id: SOURCE_NODE_ID,
        type: 'mega',
        position: { x: 0, y: 0 },
        data: { role: 'source', fields: sourceTree.fields },
      },
      {
        id: TARGET_NODE_ID,
        type: 'mega',
        position: { x: 700, y: 0 },
        data: { role: 'target', fields: targetTree.fields },
      },
      {
        id: 'gp',
        type: 'transform',
        position: { x: 350, y: 100 },
        data: { defType: 'geoPoint', config: {}, inputs: geoPointDef.inputs, outputs: geoPointDef.outputs },
      },
    ]

    const geoEdges: Edge[] = [
      { id: 'e1', source: SOURCE_NODE_ID, sourceHandle: '$.longitude', target: 'gp', targetHandle: 'lon' },
      { id: 'e3', source: 'gp', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.geometry_column' },
    ]

    const { fields } = compileCanvas(geoNodes, geoEdges)
    expect(fields['$.geometry_column']).toEqual({ op: 'geoPoint', lon: '$.longitude', lat: '' })
  })

  it('drops an unconnected interior concat port instead of persisting an empty input', () => {
    // in0 and in2 are wired, in1 is left empty — the compiled inputs must be compacted so the
    // backend never receives a bare '' (which it rejects as a blank copy source path).
    const concatDef = transformDef('concat')

    const cNodes: Node[] = [
      {
        id: SOURCE_NODE_ID,
        type: 'mega',
        position: { x: 0, y: 0 },
        data: { role: 'source', fields: sourceTree.fields },
      },
      {
        id: TARGET_NODE_ID,
        type: 'mega',
        position: { x: 700, y: 0 },
        data: { role: 'target', fields: targetTree.fields },
      },
      {
        id: 'c',
        type: 'transform',
        position: { x: 350, y: 100 },
        data: { defType: 'concat', config: {}, inputs: concatInputPorts(3), outputs: concatDef.outputs },
      },
    ]

    const cEdges: Edge[] = [
      { id: 'e1', source: SOURCE_NODE_ID, sourceHandle: '$.name', target: 'c', targetHandle: 'in0' },
      { id: 'e2', source: SOURCE_NODE_ID, sourceHandle: '$.suffix', target: 'c', targetHandle: 'in2' },
      { id: 'e3', source: 'c', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.fullCode' },
    ]

    const { fields } = compileCanvas(cNodes, cEdges)
    expect(fields['$.fullCode']).toEqual({ op: 'concat', inputs: ['$.name', '$.suffix'] })
  })

  it('does not wire an unconnected conversion input to the source node', () => {
    const config: MappingConfig = {
      $schema: 'https://civitasconnect.digital/core/mapping/v1',
      source: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000041:1.0.0',
      target: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000042:1.0.0',
      fields: { '$.title': { op: 'toString', input: '' } },
      positions: {},
    }
    const built = decompileConfig(config, sourceTree, targetTree)
    expect(built.edges.some(e => e.source === SOURCE_NODE_ID)).toBe(false)
    expect(built.edges).toHaveLength(1)
    expect(built.edges[0]).toMatchObject({ target: TARGET_NODE_ID, targetHandle: '$.title' })
  })

  it('restores a single shared node when one transform feeds multiple target ports', () => {
    const config: MappingConfig = {
      $schema: 'https://civitasconnect.digital/core/mapping/v1',
      source: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000041:1.0.0',
      target: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000042:1.0.0',
      fields: {
        '$.title': { op: 'const', value: 'x', valueType: 'String' },
        '$.fullCode': { op: 'const', value: 'x', valueType: 'String' },
      },
      positions: {},
    }
    const built = decompileConfig(config, sourceTree, targetTree)
    const transformNodes = built.nodes.filter(n => n.type === 'transform')
    expect(transformNodes).toHaveLength(1)
    const targetEdges = built.edges.filter(e => e.target === TARGET_NODE_ID)
    expect(targetEdges).toHaveLength(2)
    expect(targetEdges.every(e => e.source === transformNodes[0].id)).toBe(true)
    expect(targetEdges.map(e => e.targetHandle).sort()).toEqual(['$.fullCode', '$.title'])
  })

  it('reads a Literal saved with the retired Json type as String, and saves it as String', () => {
    const config: MappingConfig = {
      $schema: 'https://civitasconnect.digital/core/mapping/v1',
      source: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000041:1.0.0',
      target: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000042:1.0.0',
      fields: { '$.title': { op: 'const', value: '{"key": "value"}', valueType: 'Json' } },
      positions: {},
    }
    const built = decompileConfig(config, sourceTree, targetTree)
    const literal = built.nodes.find(n => n.type === 'transform')
    expect(literal?.data).toMatchObject({
      config: { type: 'String', value: '{"key": "value"}' },
      outputs: [{ type: 'scalar', dataType: 'str' }],
    })

    const recompiled = compileCanvas(built.nodes, built.edges)
    expect(recompiled.fields['$.title']).toEqual({ op: 'const', value: '{"key": "value"}', valueType: 'String' })
  })

  it('flags a transform whose output is not wired to the target', () => {
    // 'i' (toString) only has its input connected; 'c' (concat) reaches the target.
    const partialEdges: Edge[] = [
      { id: 'e2', source: SOURCE_NODE_ID, sourceHandle: '$.id', target: 'i', targetHandle: 'in' },
      { id: 'e4', source: SOURCE_NODE_ID, sourceHandle: '$.suffix', target: 'c', targetHandle: 'in1' },
      { id: 'e5', source: 'c', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.fullCode' },
    ]
    const unconnected = findUnconnectedTransformNodes(nodes, partialEdges)
    expect(unconnected.map(n => n.id)).toEqual(['i'])
  })

  it('flags nothing when every transform reaches the target', () => {
    expect(findUnconnectedTransformNodes(nodes, edges)).toHaveLength(0)
  })

  it('round-trips a toDateTime node, keeping it distinct from toDate', () => {
    const toDateTime = transformDef('toDateTime')
    const dtTarget: SchemaTree = {
      name: 'tgt',
      fields: [{ path: '$.observedAt', name: 'observedAt', type: 'datetime', portType: 'scalar' }],
    }
    const dtNodes: Node[] = [
      {
        id: SOURCE_NODE_ID,
        type: 'mega',
        position: { x: 0, y: 0 },
        data: { role: 'source', fields: sourceTree.fields },
      },
      {
        id: TARGET_NODE_ID,
        type: 'mega',
        position: { x: 700, y: 0 },
        data: { role: 'target', fields: dtTarget.fields },
      },
      {
        id: 'dt',
        type: 'transform',
        position: { x: 300, y: 40 },
        data: {
          defType: 'toDateTime',
          config: { pattern: "yyyy-MM-dd'T'HH:mm:ssXXX" },
          inputs: toDateTime.inputs,
          outputs: toDateTime.outputs,
        },
      },
    ]
    const dtEdges: Edge[] = [
      { id: 'd1', source: SOURCE_NODE_ID, sourceHandle: '$.name', target: 'dt', targetHandle: 'in' },
      { id: 'd2', source: 'dt', sourceHandle: 'out', target: TARGET_NODE_ID, targetHandle: '$.observedAt' },
    ]

    const compiled = compileCanvas(dtNodes, dtEdges)
    expect(compiled.fields['$.observedAt']).toEqual({
      op: 'toDateTime',
      input: '$.name',
      pattern: "yyyy-MM-dd'T'HH:mm:ssXXX",
    })

    const built = decompileConfig({ ...compiled }, sourceTree, dtTarget)
    const restored = built.nodes.find(n => n.type === 'transform')
    expect(restored?.data.defType).toBe('toDateTime')
    expect(compileCanvas(built.nodes, built.edges).fields).toEqual(compiled.fields)
  })

  it.each(['milliseconds', 'seconds'] as const)('round-trips an epoch toDateTime node with %s unit', unit => {
    const source: SchemaTree = {
      name: 'src',
      fields: [{ path: '$.timestamp', name: 'timestamp', type: 'int', portType: 'scalar' }],
    }
    const target: SchemaTree = {
      name: 'tgt',
      fields: [{ path: '$.observedAt', name: 'observedAt', type: 'datetime', portType: 'scalar' }],
    }
    const config: MappingConfig = {
      fields: {
        '$.observedAt': { op: 'toDateTime', input: '$.timestamp', inputType: 'epoch', unit },
      },
      positions: {},
    }

    const built = decompileConfig(config, source, target)
    const transform = built.nodes.find(node => node.type === 'transform')
    expect((transform?.data as TransformNodeData).inputs?.[0].accepts).toContain('int')
    expect(compileCanvas(built.nodes, built.edges).fields).toEqual(config.fields)
  })

  it('round-trips: compile → decompile → compile is stable', () => {
    const compiled = compileCanvas(nodes, edges)

    const config: MappingConfig = {
      $schema: 'https://civitasconnect.digital/core/mapping/v1',
      source: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000041:1.0.0',
      target: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000042:1.0.0',
      ...compiled,
    }
    const built = decompileConfig(config, sourceTree, targetTree)
    const recompiled = compileCanvas(built.nodes, built.edges)
    expect(recompiled.fields).toEqual(compiled.fields)
    expect(Object.keys(recompiled.positions).sort()).toEqual(Object.keys(compiled.positions).sort())
  })
})

const documentOf = (fields: Record<string, ValueNode>) => ({
  $schema: CONTRACT_URIS.mapping,
  id: 'urn:core:platform:civitas:mapping:common:2e01b235-7928-8608-863f-5f7123472030:1.0.0',
  source: 'urn:core:platform:civitas:datastructure:common:531147d0-9580-8544-8601-804d11141d60:1.0.0',
  target: 'urn:core:platform:civitas:datastructure:common:45074f30-2cfc-8d5e-8e70-95366202ba43:1.0.0',
  fields,
})

describe('The operation the Mapping editor offers', () => {
  const expectedOperation: Record<ContractOperation, ValueNode> = {
    copy: '$.source',
    concat: { op: 'concat', separator: '-', inputs: ['$.id', '$.suffix'] },
    const: { op: 'const', value: 'fixed', valueType: 'String' },
    toString: { op: 'toString', input: '$.id' },
    toInt: { op: 'toInt', input: '$.id' },
    toFloat: { op: 'toFloat', input: '$.id' },
    toDate: { op: 'toDate', input: '$.day', pattern: 'yyyy-MM-dd' },
    format: { op: 'format', input: '$.when', pattern: 'yyyy-MM-dd' },
    geoPoint: { op: 'geoPoint', lon: '$.longitude', lat: '$.latitude' },
  }

  it.each(mappingFixtures)('$operation compiles to its CORE operation', fixture => {
    const { fields } = compileCanvas(fixture.nodes, fixture.edges)
    expect(fields[fixture.targetPath]).toEqual(expectedOperation[fixture.operation])
  })

  it.each(mappingFixtures)('$operation produces a contract-valid mapping document', fixture => {
    const { fields } = compileCanvas(fixture.nodes, fixture.edges)
    expect(contractErrors('mapping', documentOf(fields))).toEqual([])
  })

  it.each(mappingFixtures)('$operation is unchanged after rehydration', fixture => {
    const fields = { [fixture.targetPath]: expectedOperation[fixture.operation] }
    const built = decompileConfig({ fields, positions: {} }, fixtureSourceTree, fixture.targetTree)

    const restored = built.nodes.find(node => node.type === 'transform')
    expect(restored?.data.defType).toBe(fixture.operation === 'copy' ? undefined : fixture.operation)
    expect(compileCanvas(built.nodes, built.edges).fields).toEqual(fields)
  })

  it('compiles a direct edge to the bare path, not a copy object', () => {
    const copy = mappingFixtures.find(fixture => fixture.operation === 'copy')!
    const { fields } = compileCanvas(copy.nodes, copy.edges)
    expect(typeof fields[copy.targetPath]).toBe('string')
  })

  it('offers the same operations the mapping contract defines', () => {
    const defs = readContract('mapping').$defs as Record<
      string,
      { properties?: { op?: { const?: string } }; oneOf?: { properties?: { op?: { const?: string } } }[] }
    >
    const defined = Object.values(defs)
      .map(def => def.properties?.op?.const ?? def.oneOf?.[0]?.properties?.op?.const)
      .filter(Boolean)
      .sort()

    // 'copy' is the direct edge, it is not offered in the palette.
    expect([...Object.keys(mappingRegistry.byType), 'copy'].sort()).toEqual(defined)
  })

  it('offers typed controls for the date-time input type and epoch unit', () => {
    const configFields = Object.fromEntries(
      mappingRegistry.list.map(def => [
        def.type,
        Object.fromEntries(def.config.map(field => [field.key, field.control])),
      ]),
    )

    expect(configFields).toEqual({
      const: { type: 'select', value: 'text' },
      concat: { separator: 'text' },
      geoPoint: {},
      toString: {},
      toInt: {},
      toFloat: {},
      toUuid: {},
      toDate: { pattern: 'text' },
      toDateTime: { inputType: 'select', pattern: 'text', unit: 'select' },
      format: { pattern: 'text' },
    })
  })
})

describe('nested operations', () => {
  const dateChain: ValueNode = {
    op: 'format',
    input: { op: 'toDate', input: '$.day', pattern: 'yyyy-MM-dd' },
    pattern: 'yyyy-MM-dd',
  }

  const expectedFields: Record<string, Record<string, ValueNode>> = {
    'three levels': {
      '$.fullCode': { op: 'concat', separator: '-', inputs: [dateChain, '$.suffix'] },
    },
    'both fixed inputs of geoPoint': {
      '$.geometry': {
        op: 'geoPoint',
        lon: { op: 'toFloat', input: '$.longitude' },
        lat: { op: 'toFloat', input: '$.latitude' },
      },
    },
    'one transform chain feeding two target fields': { '$.printed': dateChain, '$.text': dateChain },
  }

  it.each(nestedFixtures)('$label compiles to a nested CORE operation', fixture => {
    expect(compileCanvas(fixture.nodes, fixture.edges).fields).toEqual(expectedFields[fixture.label])
  })

  it.each(nestedFixtures)('$label produces a contract-valid mapping document', fixture => {
    const { fields } = compileCanvas(fixture.nodes, fixture.edges)
    expect(contractErrors('mapping', documentOf(fields))).toEqual([])
  })

  it.each(nestedFixtures)('$label is unchanged after rehydration', fixture => {
    const fields = expectedFields[fixture.label]
    const built = decompileConfig({ fields, positions: {} }, fixtureSourceTree, fixture.targetTree)
    expect(compileCanvas(built.nodes, built.edges).fields).toEqual(fields)
  })

  it('restores a transform chain feeding two target fields as one set of nodes', () => {
    const shared = nestedFixtures.find(fixture => fixture.label === 'one transform chain feeding two target fields')!
    const compiled = compileCanvas(shared.nodes, shared.edges)

    const built = decompileConfig({ ...compiled }, fixtureSourceTree, shared.targetTree)
    expect(built.nodes.filter(node => node.type === 'transform')).toHaveLength(2)
  })
})

describe('a copy operation written as an object with sourcePath', () => {
  const copy = mappingFixtures.find(fixture => fixture.operation === 'copy')!
  const objectForm: ValueNode = { op: 'copy', sourcePath: '$.source' }

  const reopened = (value: ValueNode) =>
    decompileConfig({ ...documentOf({ '$.target': value }), positions: {} }, fixtureSourceTree, copy.targetTree)

  const savedAgain = (value: ValueNode) => {
    const built = reopened(value)
    return compileCanvas(built.nodes, built.edges).fields
  }

  it('builds an edge from the source field it names', () => {
    const edge = reopened(objectForm).edges.find(e => e.target === TARGET_NODE_ID && e.targetHandle === '$.target')
    expect(edge?.source).toBe(SOURCE_NODE_ID)
    expect(edge?.sourceHandle).toBe('$.source')
  })

  it('means the same as the shorthand path once saved again', () => {
    expect(savedAgain(objectForm)).toEqual(savedAgain('$.source'))
    expect(savedAgain(objectForm)['$.target']).toBe('$.source')
  })
})

describe('a direct copy into a target with more than one type', () => {
  const source: SchemaTree = {
    name: 'src',
    fields: [
      { path: '$.temp', name: 'temp', type: 'number', portType: 'scalar' },
      { path: '$.count', name: 'count', type: 'int', portType: 'scalar' },
      { path: '$.alarm', name: 'alarm', type: 'bool', portType: 'scalar' },
      { path: '$.label', name: 'label', type: 'str', portType: 'scalar' },
      { path: '$.mixed', name: 'mixed', type: 'str', portType: 'scalar', anyOf: ['str', 'bool', 'number'] },
      { path: '$.textual', name: 'textual', type: 'str', portType: 'scalar', anyOf: ['str', 'date'] },
      { path: '$.located', name: 'located', type: 'str', portType: 'scalar', anyOf: ['str', 'number', 'Point'] },
    ],
  }
  const target: SchemaTree = {
    name: 'tgt',
    fields: [
      {
        path: '$.result',
        name: 'result',
        type: 'str',
        portType: 'scalar',
        anyOf: ['str', 'number', 'int', 'bool', 'date', 'Point'],
      },
      { path: '$.value', name: 'value', type: 'number', portType: 'scalar' },
    ],
  }

  const savedCopy = (sourcePath: string, targetPath = '$.result') =>
    compileCanvas(
      [
        { id: SOURCE_NODE_ID, type: 'mega', position: { x: 0, y: 0 }, data: { role: 'source', fields: source.fields } },
        { id: TARGET_NODE_ID, type: 'mega', position: { x: 0, y: 0 }, data: { role: 'target', fields: target.fields } },
      ],
      [{ id: 'e', source: SOURCE_NODE_ID, sourceHandle: sourcePath, target: TARGET_NODE_ID, targetHandle: targetPath }],
    ).fields[targetPath]

  it.each([
    ['$.temp', 'Number'],
    ['$.count', 'Integer'],
    ['$.alarm', 'Boolean'],
  ])('names the type of the source field %s, so the sink keeps it a JSON %s', (sourcePath, valueType) => {
    expect(savedCopy(sourcePath)).toEqual({ op: 'copy', sourcePath, valueType })
  })

  it('names the type Any for a source with more than one type that can be a number or a boolean', () => {
    expect(savedCopy('$.mixed')).toEqual({ op: 'copy', sourcePath: '$.mixed', valueType: 'Any' })
  })

  it('stays a plain path for a text source, also with more than one text type', () => {
    expect(savedCopy('$.label')).toBe('$.label')
    expect(savedCopy('$.textual')).toBe('$.textual')
  })

  it('stays a plain path for a source with more than one type that can be a geometry', () => {
    expect(savedCopy('$.located')).toBe('$.located')
  })

  it('stays a plain path for a target with one type', () => {
    expect(savedCopy('$.temp', '$.value')).toBe('$.temp')
  })

  it('keeps the type when the Mapping is opened and saved again', () => {
    const built = decompileConfig(
      { ...documentOf({ '$.result': { op: 'copy', sourcePath: '$.temp', valueType: 'Number' } }), positions: {} },
      source,
      target,
    )
    expect(compileCanvas(built.nodes, built.edges).fields['$.result']).toEqual({
      op: 'copy',
      sourcePath: '$.temp',
      valueType: 'Number',
    })
  })
})
