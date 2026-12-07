import type { Edge, Node } from '@xyflow/react'

import type { PortStatus } from '@/components/node-editor'
import type { PortType, TransformNodeData } from '@/components/node-editor/types'

import type { FieldNode } from './_types'
import { fieldTypesCompatible, isGeometryType } from './_types'
import { findUnconnectedTransformNodes, SOURCE_NODE_ID, TARGET_NODE_ID } from './compile'
import { resolveCoveredLeaf } from './schema/fieldTree'
import { mappingRegistry } from './transforms'

export interface MappingCounts {
  mapped: number
  unmapped: number
  errors: number
}

export interface MappingStatus {
  sourcePortStatus: Record<string, PortStatus>
  targetPortStatus: Record<string, PortStatus>
  /** nodeId → portId → status, for transform nodes only. */
  transformPortStatus: Record<string, Record<string, PortStatus>>
  invalidEdgeIds: string[]
  counts: MappingCounts
}

export interface PortInfo {
  type: PortType
  sub?: string
  /**
   * Input-only: accepted source subtypes. If present, the from `sub` must be one of the accepted
   * types instead of equal to the to `sub`.
   */
  accepts?: readonly string[]
  /**
   * Output-only: the subtypes a value can have when there is more than one (a source field with
   * JSON Schema `anyOf`). Every one of them must fit the input.
   */
  anyOf?: readonly string[]
}

/** The port of a source or target field. A target with `anyOf` accepts each of its types. */
export const fieldPortInfo = (field: FieldNode, role: 'source' | 'target'): PortInfo => {
  // `sub` is the concrete field type (incl. geometry names like 'Point') so the exact subtype
  // check matches Point↔Point and blocks Point↔Polygon.
  const info: PortInfo = { type: field.portType, sub: field.type }
  if (!field.anyOf) return info
  return role === 'source' ? { ...info, anyOf: field.anyOf } : { ...info, accepts: field.anyOf }
}

export type EndpointInfo = (nodeId: string, handleId: string) => PortInfo | null

/**
 * Two ports are compatible when:
 * Both must share the port category (scalar / geometry / array / object), except that a target with
 * `accepts` (a field with JSON Schema `anyOf`) takes a scalar and a geometry port. A source with
 * `anyOf` has the category of each of its subtypes, so each must fit the category of `to`, in any
 * order of the subtypes
 * For scalar and geometry the subtype decides, first matching rule wins. The subtypes of `from` are
 * its `anyOf`, else its `sub`:
 *  1. `to.accepts` is set → `from` must have subtypes, and each must be one of them (numeric inputs
 *     take str/int/number, an `anyOf` target takes each of its types).
 *  2. `to` carries a `sub` → each subtype of `from` must equal it (int↔int, Point↔Point).
 *  3. either has no subtype → compatible (`toString`, `concat`); every output carries one.
 */
/** The port category of a subtype of a scalar or geometry port. */
const valueCategoryOf = (sub: string): PortType => (isGeometryType(sub) ? 'geometry' : 'scalar')

export const portsCompatible = (from: PortInfo | null, to: PortInfo | null): boolean => {
  if (!from || !to) return false
  // A target with `anyOf` can take a scalar and a geometry; its accepted types decide below.
  const isValuePort = (type: PortType) => type === 'scalar' || type === 'geometry'
  const canCrossValuePorts = !!to.accepts && isValuePort(from.type) && isValuePort(to.type)
  if (from.anyOf && !canCrossValuePorts) {
    if (!from.anyOf.every(sub => valueCategoryOf(sub) === to.type)) return false
  } else if (from.type !== to.type && !canCrossValuePorts) return false
  if (from.type === 'scalar' || from.type === 'geometry') {
    const fromSubs = from.anyOf ?? (from.sub ? [from.sub] : [])
    const accepts = to.accepts
    if (accepts) return fromSubs.length > 0 && fromSubs.every(sub => accepts.includes(sub))
    if (to.sub) return fromSubs.every(sub => sub === to.sub)
  }
  return true
}

/**
 * Edges whose endpoints both resolve but whose types no longer match, e.g. a literal's type was
 * changed after it was connected.
 */
export const findInvalidEdges = (edges: Edge[], endpointInfo: EndpointInfo): Edge[] =>
  edges.filter(edge => {
    const from = endpointInfo(edge.source, edge.sourceHandle ?? '')
    const to = endpointInfo(edge.target, edge.targetHandle ?? '')
    return !!from && !!to && !portsCompatible(from, to)
  })

/** Transform nodes that don't reach the target — compileCanvas drops these on save. */
const droppedNodeIds = (nodes: Node[], edges: Edge[]): Set<string> =>
  new Set(findUnconnectedTransformNodes(nodes, edges).map(n => n.id))

export interface NodeConfigErrors {
  /** nodeId → fieldKey → i18n key, for every wired transform node. */
  byNode: Record<string, Record<string, string>>
  /** How many of those reach the target and therefore block saving. */
  blockingCount: number
}

/**
 * Config errors of the transform nodes the user has wired up. A node is checked once it has an
 * outgoing edge, so the error shows the moment the connection is drawn. Only nodes that reach
 * the target count as blocking: compileCanvas drops the rest, and the unconnected-transform
 * warning already covers them.
 */
export const findNodeConfigErrors = (nodes: Node[], edges: Edge[]): NodeConfigErrors => {
  const wired = new Set(edges.map(e => e.source))
  const dropped = droppedNodeIds(nodes, edges)
  const byNode: Record<string, Record<string, string>> = {}
  let blockingCount = 0

  for (const node of nodes) {
    if (node.type !== 'transform' || !wired.has(node.id)) continue
    const data = node.data as TransformNodeData
    const fieldErrors = mappingRegistry.byType[data.defType]?.validate?.(data.config)
    if (!fieldErrors) continue
    byNode[node.id] = fieldErrors
    if (!dropped.has(node.id)) blockingCount++
  }

  return { byNode, blockingCount }
}

/** True when `path` is a descendant of `ancestor` in the JSONPath hierarchy. */
const isDescendantOf = (path: string, ancestor: string): boolean =>
  path !== ancestor && path.startsWith(ancestor) && (path[ancestor.length] === '.' || path[ancestor.length] === '[')

/**
 * Finds the connected ancestor object that covers `path` (the longest connected
 * target prefix), if any.
 */
const findCoveringAncestor = (path: string, connectedTargets: string[]): string | undefined =>
  connectedTargets.filter(ancestor => isDescendantOf(path, ancestor)).sort((a, b) => b.length - a.length)[0]

/** Strips the last JSONPath segment, e.g. "$.a.b[].c" → "$.a.b[]". */
const parentPath = (path: string): string => path.replace(/(\.[^.[]+|\[\])$/, '')

/** Builds the chain of field names from a covering ancestor down to a leaf. */
const relativeNameChain = (ancestorPath: string, leafPath: string, targetFields: Map<string, FieldNode>): string[] => {
  const names: string[] = []
  let current = leafPath
  while (current !== ancestorPath && current.length > 0) {
    const field = targetFields.get(current)
    if (!field) break
    names.unshift(field.name)
    const next = parentPath(current)
    if (next === current) break
    current = next
  }
  return names
}

/** Per-port state (§12) plus toolbar counts derived from the current nodes and edges. */
export const computeStatus = (
  nodes: Node[],
  edges: Edge[],
  sourceFields: Map<string, FieldNode>,
  targetFields: Map<string, FieldNode>,
  endpointInfo: EndpointInfo,
): MappingStatus => {
  const sourcePortStatus: Record<string, PortStatus> = {}
  const targetPortStatus: Record<string, PortStatus> = {}
  const transformPortStatus: Record<string, Record<string, PortStatus>> = {}

  const invalidEdges = findInvalidEdges(edges, endpointInfo)
  // Both ends of a broken edge go red so the cause (e.g. the retyped literal) is visible too.
  // Mega-node source ports are the exception: they never go red.
  const markMismatch = (nodeId: string, handleId: string) => {
    if (nodeId === SOURCE_NODE_ID || nodeId === TARGET_NODE_ID) return
    transformPortStatus[nodeId] = { ...transformPortStatus[nodeId], [handleId]: 'mismatch' }
  }
  invalidEdges.forEach(edge => {
    markMismatch(edge.source, edge.sourceHandle ?? '')
    markMismatch(edge.target, edge.targetHandle ?? '')
  })

  const consumed = new Set(edges.filter(e => e.source === SOURCE_NODE_ID).map(e => e.sourceHandle ?? ''))
  sourceFields.forEach((_field, path) => {
    sourcePortStatus[path] = consumed.has(path) ? 'consumed' : 'unused'
  })

  // Connected target paths and, for direct source→target edges, the source field they map to.
  const targetEdges = edges.filter(e => e.target === TARGET_NODE_ID)
  const connectedTargets = targetEdges.map(e => e.targetHandle ?? '')
  const sourcePathByTarget = new Map(
    targetEdges.filter(e => e.source === SOURCE_NODE_ID).map(e => [e.targetHandle ?? '', e.sourceHandle ?? '']),
  )

  let mapped = 0
  let unmapped = 0
  // Only edges that end up in the compiled mapping block saving; the rest are dropped on save
  // and merely show red. The direct-edge branch below must not count them again.
  const dropped = droppedNodeIds(nodes, edges)
  let errors = invalidEdges.filter(e => !dropped.has(e.target)).length

  targetFields.forEach((field, path) => {
    const edge = targetEdges.find(e => (e.targetHandle ?? '') === path)
    const isLeaf = !field.children?.length

    // Directly connected target port.
    if (edge) {
      const src = endpointInfo(edge.source, edge.sourceHandle ?? '')
      const isMismatch = !!src && !portsCompatible(src, fieldPortInfo(field, 'target'))

      targetPortStatus[path] = isMismatch ? 'mismatch' : 'mapped'

      if (isLeaf && !isMismatch) mapped++
      return
    }

    // Covered by a connected ancestor object: only auto-map when an exact-name,
    // matching-type source counterpart exists. Otherwise the field stays unmapped.
    const ancestorPath = findCoveringAncestor(path, connectedTargets)
    const ancestorSourcePath = ancestorPath ? sourcePathByTarget.get(ancestorPath) : undefined
    const ancestorSource = ancestorSourcePath ? sourceFields.get(ancestorSourcePath) : undefined

    if (ancestorPath && ancestorSource) {
      const names = relativeNameChain(ancestorPath, path, targetFields)
      const counterpart = resolveCoveredLeaf(ancestorSource, names)
      // Geometries are first-class types (Point, Polygon, …), so exact-type equality
      // already enforces Point↔Point and rejects Point↔Polygon.
      if (counterpart && fieldTypesCompatible(counterpart, field)) {
        targetPortStatus[path] = 'mapped'
        if (isLeaf) mapped++
        return
      }
      if (counterpart) {
        // Same-name field exists but the type differs.
        targetPortStatus[path] = 'mismatch'
        if (isLeaf) errors++
        return
      }
    }

    targetPortStatus[path] = 'unused'
    if (isLeaf) unmapped++
  })

  return {
    sourcePortStatus,
    targetPortStatus,
    transformPortStatus,
    invalidEdgeIds: invalidEdges.map(e => e.id),
    counts: { mapped, unmapped, errors },
  }
}
