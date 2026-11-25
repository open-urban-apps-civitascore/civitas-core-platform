import { z } from 'zod'

import { PINNED_DATASTRUCTURE_URN } from '@/utils/coreUrn'

import { readStoredType } from './legacyTypes'

// A diagram saved before a type was retired still names it; it reads as the type that replaced it.
export const PrimitiveTypeSchema = z.preprocess(
  readStoredType,
  z.enum(['String', 'Integer', 'Boolean', 'Number', 'Date', 'DateTime', 'Uuid']),
)

export const GeometryTypeSchema = z.enum([
  'Point',
  'LineString',
  'Polygon',
  'MultiPoint',
  'MultiLineString',
  'MultiPolygon',
  'GeometryCollection',
])

export const TypeReferenceSchema = z.object({
  id: z.string(),
  name: z.string(),
  isExternal: z.boolean().optional(),
  href: z.string().optional(),
})

export const AttributeTypeSchema = z.union([PrimitiveTypeSchema, GeometryTypeSchema, TypeReferenceSchema])

export const ReturnTypeSchema = z.union([AttributeTypeSchema, z.literal('void')])

export const VisibilitySchema = z.enum(['public', 'private', 'protected', 'package'])

export const AttributeMetaSchema = z.object({
  gisInfo: z
    .object({
      crs: z.string(),
    })
    .optional(),
  schemaKeywords: z.record(z.string(), z.unknown()).optional(),
  itemSchemaKeywords: z.record(z.string(), z.unknown()).optional(),
})

export const AttributeSchema = z.object({
  id: z.string(),
  name: z.string(),
  type: AttributeTypeSchema,
  visibility: VisibilitySchema.optional(),
  isStatic: z.boolean().optional(),
  isId: z.boolean().optional(),
  isReadonly: z.boolean().optional(),
  multiplicity: z.string().optional(),
  defaultValue: z.string().optional(),
  format: z.string().optional(),
  meta: AttributeMetaSchema.optional(),
})

export const ParameterSchema = z.object({
  id: z.string(),
  name: z.string(),
  type: AttributeTypeSchema,
  direction: z.enum(['in', 'out', 'inout', 'return']).optional(),
  multiplicity: z.string().optional(),
})

export const OperationSchema = z.object({
  id: z.string(),
  name: z.string(),
  returnType: ReturnTypeSchema.optional(),
  visibility: VisibilitySchema.optional(),
  isStatic: z.boolean().optional(),
  isAbstract: z.boolean().optional(),
  parameters: z.array(ParameterSchema).default([]),
})

export const EnumLiteralSchema = z.object({
  id: z.string(),
  name: z.string(),
  value: z.union([z.string(), z.number()]).optional(),
})

const baseDatastructureElementFields = {
  id: z.string(),
  name: z.string(),
  stereotype: z.string().optional(),
  documentation: z.string().optional(),
  package: z.string().optional(),
  isRoot: z.boolean().optional(),
}

export const ClassElementSchema = z.object({
  ...baseDatastructureElementFields,
  type: z.literal('class'),
  attributes: z.array(AttributeSchema).default([]),
  operations: z.array(OperationSchema).default([]),
  isAbstract: z.boolean().optional(),
})

export const AbstractClassElementSchema = z.object({
  ...baseDatastructureElementFields,
  type: z.literal('abstractClass'),
  attributes: z.array(AttributeSchema).default([]),
  operations: z.array(OperationSchema).default([]),
})

export const InterfaceElementSchema = z.object({
  ...baseDatastructureElementFields,
  type: z.literal('interface'),
  operations: z.array(OperationSchema).default([]),
})

export const EnumerationElementSchema = z.object({
  ...baseDatastructureElementFields,
  type: z.literal('enumeration'),
  literals: z.array(EnumLiteralSchema).default([]),
})

export const DatastructureElementSchema = z.discriminatedUnion('type', [
  ClassElementSchema,
  AbstractClassElementSchema,
  InterfaceElementSchema,
  EnumerationElementSchema,
])

export const RelationshipTypeSchema = z.enum([
  'association',
  'aggregation',
  'composition',
  'inheritance',
  'realization',
  'dependency',
])

export const RelationshipSchema = z.object({
  id: z.string(),
  type: RelationshipTypeSchema,
  source: z.string(),
  target: z.string(),
  sourceMultiplicity: z.string().optional(),
  targetMultiplicity: z.string().optional(),
  sourceRole: z.string().optional(),
  targetRole: z.string().optional(),
  name: z.string().optional(),
  isNavigable: z.boolean().optional(),
  isBidirectional: z.boolean().optional(),
})

export const DatastructureNodeDataSchema = z.object({
  element: DatastructureElementSchema,
  label: z.string().default(''),
})

export const DatastructureNodeSchema = z.object({
  id: z.string(),
  type: z.enum(['class', 'abstractClass', 'interface', 'enumeration']),
  position: z.object({
    x: z.number(),
    y: z.number(),
  }),
  data: DatastructureNodeDataSchema,
})

export const DatastructureEdgeDataSchema = z.object({
  relationship: RelationshipSchema,
  label: z.string().optional(),
})

export const DatastructureEdgeSchema = z.object({
  id: z.string(),
  type: RelationshipTypeSchema,
  source: z.string(),
  target: z.string(),
  sourceHandle: z.string().nullish(),
  targetHandle: z.string().nullish(),
  data: DatastructureEdgeDataSchema.optional(),
})

export const ViewportSchema = z.object({
  x: z.number(),
  y: z.number(),
  zoom: z.number(),
})

export const RawDatastructureDiagramSchema = z.object({
  id: z.string().optional(),
  name: z.string().default(''),
  description: z.string().optional(),
  nodes: z.array(DatastructureNodeSchema).default([]),
  edges: z.array(DatastructureEdgeSchema).default([]),
  viewport: ViewportSchema.optional(),
  lastModified: z.union([z.string(), z.date()]).optional(),
  isDirty: z.boolean().optional(),
  // The published structures the diagram was built from. Without them a file import would drop
  // the pins, and the next save would record no provenance.
  importedStructures: z
    .array(z.object({ urn: z.string().regex(PINNED_DATASTRUCTURE_URN), name: z.string() }))
    .optional(),
})

export const DatastructureDiagramSchema = RawDatastructureDiagramSchema.superRefine((diagram, ctx) => {
  const nodeIds = new Set(diagram.nodes.map(node => node.id))
  let rootCount = 0

  for (let i = 0; i < diagram.nodes.length; i++) {
    const node = diagram.nodes[i]
    if (node.data.element.id !== node.id) {
      ctx.addIssue({
        code: 'custom',
        message: `Node ${node.id} element.id does not match node id`,
        path: ['nodes', i, 'data', 'element', 'id'],
      })
    }
    if (node.data.element.type !== node.type) {
      ctx.addIssue({
        code: 'custom',
        message: `Node ${node.id} element.type does not match node type`,
        path: ['nodes', i, 'data', 'element', 'type'],
      })
    }
    if (node.data.element.isRoot) {
      rootCount++
    }
  }

  if (rootCount > 1) {
    ctx.addIssue({
      code: 'custom',
      message: 'Diagram cannot have more than one root element',
      path: ['nodes'],
    })
  }

  for (let i = 0; i < diagram.edges.length; i++) {
    const edge = diagram.edges[i]
    if (!nodeIds.has(edge.source)) {
      ctx.addIssue({
        code: 'custom',
        message: `Edge ${edge.id} source (${edge.source}) does not exist in nodes`,
        path: ['edges', i, 'source'],
      })
    }
    if (!nodeIds.has(edge.target)) {
      ctx.addIssue({
        code: 'custom',
        message: `Edge ${edge.id} target (${edge.target}) does not exist in nodes`,
        path: ['edges', i, 'target'],
      })
    }
    if (edge.data?.relationship) {
      const rel = edge.data.relationship
      if (!nodeIds.has(rel.source)) {
        ctx.addIssue({
          code: 'custom',
          message: `Relationship in edge ${edge.id} source (${rel.source}) does not exist in nodes`,
          path: ['edges', i, 'data', 'relationship', 'source'],
        })
      }
      if (!nodeIds.has(rel.target)) {
        ctx.addIssue({
          code: 'custom',
          message: `Relationship in edge ${edge.id} target (${rel.target}) does not exist in nodes`,
          path: ['edges', i, 'data', 'relationship', 'target'],
        })
      }
    }
  }
})
