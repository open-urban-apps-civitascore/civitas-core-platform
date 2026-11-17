import type { RootResolutionFailure } from '@/components/datastructure-editor/services/containment'
import {
  classifyStructuralEdge,
  INHERITANCE_RELATIONS,
  isManyMultiplicity,
  resolveRootElement,
} from '@/components/datastructure-editor/services/containment'
import { isAttributeRequired } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import type { DatastructureDiagram } from '@/components/datastructure-editor/types/diagram'
import type { Attribute, AttributeType, DatastructureElement } from '@/components/datastructure-editor/types/elements'
import { hasAttributes } from '@/components/datastructure-editor/types/elements'

import type { FieldNode, FieldType, SchemaTree } from '../_types'
import { field, GEOMETRY, isGeometryType } from '../_types'

export { GEOMETRY }

export const PRIMITIVE: Record<string, FieldType> = {
  String: 'str',
  Uuid: 'uuid',
  Integer: 'int',
  Number: 'number',
  Boolean: 'bool',
  Date: 'date',
  DateTime: 'datetime',
}

const lowerFirst = (value: string): string => value.charAt(0).toLowerCase() + value.slice(1)

// Geometries map to their concrete type name (Point, Polygon, …) so Point vs Polygon
// mismatches are caught by exact-type matching; other primitives map via PRIMITIVE.
const scalarType = (type: AttributeType): FieldType => {
  if (typeof type === 'string') return isGeometryType(type) ? type : (PRIMITIVE[type] ?? 'str')
  return 'str'
}

interface DiagramIndex {
  byKey: Map<string, DatastructureElement>
  byName: Map<string, DatastructureElement>
  outgoing: Map<string, { target: DatastructureElement; name: string; many: boolean }[]>
  /** elementId → inheritance/realization parent elements, in edge declaration order. */
  parents: Map<string, DatastructureElement[]>
}

const indexDiagram = (diagram: DatastructureDiagram): DiagramIndex => {
  const byKey = new Map<string, DatastructureElement>()
  const byName = new Map<string, DatastructureElement>()
  for (const node of diagram.nodes ?? []) {
    const el = node.data?.element
    if (!el) continue
    byKey.set(node.id, el)
    byKey.set(el.id, el)
    byName.set(el.name, el)
  }

  const outgoing = new Map<string, { target: DatastructureElement; name: string; many: boolean }[]>()
  const parents = new Map<string, DatastructureElement[]>()
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel) continue

    const containment = classifyStructuralEdge(rel)
    if (containment) {
      const container = byKey.get(containment.containerId)
      const part = byKey.get(containment.partId)
      if (!container || !part) continue

      // Mirrors the export's chain, which deliberately skips the relationship name — see
      // buildClassSchema. Both walkers must yield the same field paths, they are the mapping
      // contract.
      const name = containment.role || lowerFirst(part.name)
      const list = outgoing.get(container.id) ?? []
      list.push({ target: part, name, many: containment.isMany })
      outgoing.set(container.id, list)
      continue
    }

    if (INHERITANCE_RELATIONS.has(rel.type)) {
      const sourceEl = byKey.get(rel.source)
      const targetEl = byKey.get(rel.target)
      if (sourceEl && targetEl) {
        const list = parents.get(sourceEl.id) ?? []
        list.push(targetEl)
        parents.set(sourceEl.id, list)
      }
    }
  }

  return { byKey, byName, outgoing, parents }
}

const resolveRef = (type: AttributeType, index: DiagramIndex): DatastructureElement | null => {
  if (typeof type === 'string') return null
  return index.byKey.get(type.id) ?? index.byName.get(type.name) ?? null
}

type StructuralChild = { target: DatastructureElement; name: string; many: boolean }

/**
 * Merges values inherited transitively from an element's inheritance/realization parents with the
 * element's own values, keyed by `name`. Insertion order fixes each name's slot: parents contribute
 * first (so a name keeps its inherited position) and the first parent wins among siblings, while the
 * element's own value is set last and overrides any inherited one in place. The visited guard breaks
 * inheritance cycles.
 *
 * Parent members are flattened directly into the subclass's field tree.
 */
const mergeInherited = <T>(
  el: DatastructureElement,
  index: DiagramIndex,
  visited: Set<string>,
  ownEntries: (el: DatastructureElement) => [string, T][],
): Map<string, T> => {
  const byName = new Map<string, T>()
  for (const parent of index.parents.get(el.id) ?? []) {
    if (visited.has(parent.id)) continue
    const parentVisited = new Set([...visited, el.id, parent.id])
    for (const [name, value] of mergeInherited(parent, index, parentVisited, ownEntries)) {
      if (!byName.has(name)) byName.set(name, value)
    }
  }
  for (const [name, value] of ownEntries(el)) byName.set(name, value)
  return byName
}

const attributeEntries = (el: DatastructureElement): [string, Attribute][] =>
  hasAttributes(el) ? el.attributes.map(attr => [attr.name, attr]) : []

const buildFields = (
  el: DatastructureElement,
  base: string,
  index: DiagramIndex,
  visited: Set<string>,
): FieldNode[] => {
  const fields: FieldNode[] = []
  const childEntries = (e: DatastructureElement): [string, StructuralChild][] =>
    (index.outgoing.get(e.id) ?? []).map(child => [child.name, child])

  for (const attr of mergeInherited(el, index, visited, attributeEntries).values()) {
    const path = `${base}.${attr.name}`
    const ref = resolveRef(attr.type, index)
    const required = isAttributeRequired(attr)
    if (ref && hasAttributes(ref) && !visited.has(ref.id)) {
      const type: FieldType = isManyMultiplicity(attr.multiplicity) ? 'array' : 'object'
      const children = buildFields(ref, path + (type === 'array' ? '[]' : ''), index, new Set([...visited, el.id]))
      fields.push(field(path, attr.name, type, required, children))
    } else {
      fields.push(field(path, attr.name, scalarType(attr.type), required))
    }
  }

  for (const rel of mergeInherited(el, index, visited, childEntries).values()) {
    if (visited.has(rel.target.id)) continue
    const path = `${base}.${rel.name}`
    const type: FieldType = rel.many ? 'array' : 'object'
    const children = buildFields(rel.target, path + (type === 'array' ? '[]' : ''), index, new Set([...visited, el.id]))
    // Relationship lower bound is not threaded here; treat nested relations as optional so they
    // don't force a mapping (scalar attribute requiredness is what matters in practice).
    fields.push(field(path, rel.name, type, false, children))
  }

  return fields
}

export interface DiagramSchemaTree {
  readonly tree: SchemaTree
  /**
   * Why the diagram yields no usable root — the same condition under which the schema export
   * refuses to produce a model. Callers must surface it: the empty tree alone reads as "nothing
   * to map" although the reason is precisely known. `null` for a resolvable (or empty/enum-only)
   * diagram.
   */
  readonly failure: RootResolutionFailure | null
}

/**
 * Converts a datastructure version's `styles` (diagram) into the editor's field tree: the
 * single root class anchors its fields directly at `$` (the runtime record is the class itself).
 * A diagram without a unique root yields an empty tree rather than a guessed one, carrying the
 * typed failure; an empty diagram or an enumeration root (a scalar value at runtime) also has no
 * mappable record fields but is not a failure.
 */
export const datastructureDiagramToSchemaTree = (
  diagram: DatastructureDiagram | null | undefined,
  fallbackName: string,
): DiagramSchemaTree => {
  if (!diagram) return { tree: { name: fallbackName, fields: [] }, failure: null }
  const resolution = resolveRootElement(diagram)
  if (resolution.kind === 'enum') {
    return { tree: { name: resolution.root.name || fallbackName, fields: [] }, failure: null }
  }
  if (resolution.kind === 'invalid') {
    return { tree: { name: fallbackName, fields: [] }, failure: resolution.failure }
  }
  if (resolution.kind === 'empty') return { tree: { name: fallbackName, fields: [] }, failure: null }
  const root = resolution.root
  const index = indexDiagram(diagram)
  return {
    tree: { name: root.name || fallbackName, fields: buildFields(root, '$', index, new Set([root.id])) },
    failure: null,
  }
}
