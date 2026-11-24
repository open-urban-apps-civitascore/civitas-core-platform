/**
 * Shared containment semantics: the single source of containment direction and root-selection
 * rules consumed by the mapping-editor schema adapter and the JSON-Schema export service.
 *
 * Only relationship types in the supported release scope carry semantics here; every other type is
 * silently ignored (no containment, no parent), so a legacy model with out-of-scope edges still
 * maps — those edges simply contribute nothing. The scope itself is defined once in
 * constants/paletteItems.ts; widening it means adding the type there AND registering its
 * containment category in the set below.
 *
 * Direction rules:
 * - composition/aggregation: the diamond (= the container) is drawn at the edge target, so the
 *   target contains the source.
 * - association: no diamond; keeps its drawn direction (source → target). The target becomes a
 *   property of the source and is therefore embedded; the source stays a possible document root.
 * - inheritance/realization: the parent sits at the edge target and is embedded into the subclass
 *   (the subclass is the concrete root).
 */

import type { DatastructureDiagram } from '../types/diagram'
import type { DatastructureElement, Relationship, RelationshipType } from '../types/elements'
import { hasAttributes } from '../types/elements'

/** Structural part-of containments in scope. Its container sits at the edge target (diamond end). */
export const STRUCTURAL_RELATIONS: ReadonlySet<RelationshipType> = new Set<RelationshipType>(['composition'])

/** Structural relations whose container sits at the edge target (the diamond end). */
export const CONTAINER_AT_TARGET: ReadonlySet<RelationshipType> = new Set<RelationshipType>(['composition'])

/** Relationship types where the edge target is the parent embedded into the subclass. */
export const INHERITANCE_RELATIONS: ReadonlySet<RelationshipType> = new Set<RelationshipType>(['inheritance'])

/** A structural edge normalised into container/part orientation. */
export interface Containment {
  containerId: string
  partId: string
  role?: string
  multiplicity?: string
  isMany: boolean
}

/**
 * Lower/upper bounds of a multiplicity string; `upper === Infinity` is an unbounded (`*`) upper
 * bound. Unparseable input is treated as the UML default `1..1`.
 */
export const parseMultiplicity = (multiplicity?: string): { lower: number; upper: number } => {
  if (!multiplicity) return { lower: 1, upper: 1 }

  const trimmed = multiplicity.trim()
  if (trimmed === '') return { lower: 1, upper: 1 }
  if (trimmed === '*') return { lower: 0, upper: Infinity }

  const rangeMatch = trimmed.match(/^(\d+|\*)\.\.(\d+|\*)$/)
  if (rangeMatch) {
    const lower = rangeMatch[1] === '*' ? 0 : Number(rangeMatch[1])
    const upper = rangeMatch[2] === '*' ? Infinity : Number(rangeMatch[2])
    return { lower, upper }
  }

  const single = Number(trimmed)
  if (!Number.isNaN(single)) return { lower: single, upper: single }

  return { lower: 1, upper: 1 }
}

/** A multiplicity denotes a collection when its upper bound exceeds one. */
export const isManyMultiplicity = (multiplicity?: string): boolean => parseMultiplicity(multiplicity).upper > 1

/**
 * Normalises one relationship into container/part orientation. Returns `null` for edges that carry
 * no part-of containment — inheritance as well as any out-of-scope type (association, aggregation,
 * realization, dependency), which are ignored rather than mapped.
 */
export const classifyStructuralEdge = (rel: Relationship): Containment | null => {
  if (!STRUCTURAL_RELATIONS.has(rel.type)) return null

  const isContainerAtTarget = CONTAINER_AT_TARGET.has(rel.type)
  const containerId = isContainerAtTarget ? rel.target : rel.source
  const partId = isContainerAtTarget ? rel.source : rel.target
  const role = isContainerAtTarget ? rel.sourceRole : rel.targetRole
  const multiplicity = isContainerAtTarget ? rel.sourceMultiplicity : rel.targetMultiplicity

  return { containerId, partId, role, multiplicity, isMany: isManyMultiplicity(multiplicity) }
}

/**
 * Ids of every element that is embedded and therefore not a document root: the part side of any
 * structural edge (composition/aggregation part, association target — both end up as a property of
 * their container), and the parent (target) of an inheritance/realization edge. An embedded
 * element is reachable from a root, so surfacing it as its own root would duplicate it.
 */
export const collectContainedIds = (diagram: DatastructureDiagram): Set<string> => {
  const containedIds = new Set<string>()
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel) continue
    if (INHERITANCE_RELATIONS.has(rel.type)) {
      containedIds.add(rel.target)
      continue
    }
    const containment = classifyStructuralEdge(rel)
    // An element that contains itself is not embedded by that.
    if (containment && containment.partId !== containment.containerId) containedIds.add(containment.partId)
  }
  return containedIds
}

// An element that contains itself as a required part allows no finite record.
export const findRequiredSelfComposition = (diagram: DatastructureDiagram): string | null => {
  const nameById = new Map(elementsOf(diagram).map(e => [e.id, e.name || e.type]))
  for (const edge of diagram.edges ?? []) {
    const containment = edge.data?.relationship ? classifyStructuralEdge(edge.data.relationship) : null
    if (!containment || containment.partId !== containment.containerId) continue
    if (parseMultiplicity(containment.multiplicity).lower >= 1) {
      return nameById.get(containment.partId) ?? containment.partId
    }
  }
  return null
}

export interface CollapsedBranches {
  hiddenIds: Set<string>
  countByContainerId: Map<string, number>
}

// The parts of each container, without an element that contains itself.
export const collectPartsByContainer = (diagram: DatastructureDiagram): Map<string, string[]> => {
  const partsByContainer = new Map<string, string[]>()
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    const containment = rel ? classifyStructuralEdge(rel) : null
    if (!containment || containment.partId === containment.containerId) continue
    partsByContainer.set(containment.containerId, [
      ...(partsByContainer.get(containment.containerId) ?? []),
      containment.partId,
    ])
  }
  return partsByContainer
}

// Hides all parts below each collapsed container that is still shown and counts them there, each once.
export const collectCollapsedBranches = (
  diagram: DatastructureDiagram,
  collapsedContainerIds: ReadonlySet<string>,
): CollapsedBranches => {
  const partsByContainer = collectPartsByContainer(diagram)
  const hiddenIds = new Set<string>()
  const countByContainerId = new Map<string, number>()
  for (const containerId of partsByContainer.keys()) {
    if (!collapsedContainerIds.has(containerId) || hiddenIds.has(containerId)) continue
    const visited = new Set<string>([containerId])
    const queue = [containerId]
    while (queue.length > 0) {
      for (const partId of partsByContainer.get(queue.shift() as string) ?? []) {
        if (visited.has(partId)) continue
        visited.add(partId)
        queue.push(partId)
      }
    }
    visited.delete(containerId)
    visited.forEach(partId => hiddenIds.add(partId))
    countByContainerId.set(containerId, visited.size)
  }
  for (const containerId of countByContainerId.keys()) {
    if (hiddenIds.has(containerId)) countByContainerId.delete(containerId)
  }
  return { hiddenIds, countByContainerId }
}

/** Inheritance parents of one element, in edge declaration order. */
export const collectParentIds = (diagram: DatastructureDiagram, elementId: string): string[] => {
  const parents: string[] = []
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel || !INHERITANCE_RELATIONS.has(rel.type)) continue
    if (rel.source !== elementId) continue
    parents.push(rel.target)
  }
  return parents
}

/** Why a diagram yields no usable root; consumers render these as user-facing validation text. */
export type RootResolutionFailure =
  | { code: 'noRoot' }
  | { code: 'ambiguousRoot'; candidateNames: string[] }
  | { code: 'misdirected'; name1: string; name2: string }
  | { code: 'requiredSelfComposition'; name: string }

export type RootResolution =
  | { kind: 'empty' }
  | { kind: 'class'; root: DatastructureElement }
  | { kind: 'enum'; root: DatastructureElement }
  | { kind: 'invalid'; failure: RootResolutionFailure }

const elementsOf = (diagram: DatastructureDiagram): DatastructureElement[] =>
  (diagram.nodes ?? []).map(node => node.data?.element).filter((e): e is DatastructureElement => !!e)

const namesOf = (elements: DatastructureElement[]): string[] => elements.map(e => e.name || e.type)

/**
 * Every element id reachable from the root, following the directions in which the schema embeds:
 * structural edges container → part, inheritance/realization subclass → parent (the parent is
 * merged into the subclass), and attribute type references (an element used as an attribute's type
 * is embedded without any edge). A subclass of a reached class is deliberately NOT reached — its
 * own properties never appear in the record.
 *
 * Currently unused: root resolution refuses only a root that is itself embedded, not elements it
 * cannot reach. Kept for the planned editor warning that marks what will not carry data — do not
 * drop it as dead code.
 */
export const collectReachableIds = (diagram: DatastructureDiagram, rootId: string): Set<string> => {
  const partsByContainer = new Map<string, string[]>()
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel) continue
    if (INHERITANCE_RELATIONS.has(rel.type)) {
      partsByContainer.set(rel.source, [...(partsByContainer.get(rel.source) ?? []), rel.target])
      continue
    }
    const containment = classifyStructuralEdge(rel)
    if (containment) {
      partsByContainer.set(containment.containerId, [
        ...(partsByContainer.get(containment.containerId) ?? []),
        containment.partId,
      ])
    }
  }

  const elementById = new Map(elementsOf(diagram).map(e => [e.id, e]))
  const reachable = new Set<string>([rootId])
  const queue = [rootId]
  while (queue.length > 0) {
    const currentId = queue.shift() as string
    const next = [...(partsByContainer.get(currentId) ?? [])]
    const element = elementById.get(currentId)
    if (element && hasAttributes(element)) {
      for (const attr of element.attributes) {
        if (typeof attr.type !== 'string' && attr.type.id) next.push(attr.type.id)
      }
    }
    for (const id of next) {
      if (reachable.has(id)) continue
      reachable.add(id)
      queue.push(id)
    }
  }
  return reachable
}

/** Names both ends of the first relation that embeds the root: composition part or inheritance parent. */
const findRelationEmbeddingRoot = (
  diagram: DatastructureDiagram,
  rootId: string,
): { name1: string; name2: string } | null => {
  const nameById = new Map(elementsOf(diagram).map(e => [e.id, e.name || e.type]))
  for (const edge of diagram.edges ?? []) {
    const rel = edge.data?.relationship
    if (!rel) continue

    const containment = classifyStructuralEdge(rel)
    const isRootEmbedded = INHERITANCE_RELATIONS.has(rel.type)
      ? rel.target === rootId
      : containment?.partId === rootId && containment.containerId !== rootId
    if (!isRootEmbedded) continue

    const name1 = nameById.get(rel.source)
    const name2 = nameById.get(rel.target)
    if (name1 && name2) return { name1, name2 }
  }
  return null
}

/**
 * The single hierarchy root of a diagram: the explicitly flagged element (`isRoot`, set via the
 * editor's root checkbox) or, without a flag, strictly the one non-embedded, non-enumeration
 * element. The only way to fail is an unresolvable root — several flags or several derivation
 * candidates (`ambiguousRoot`), or a fully embedded/cyclic diagram (`noRoot`) — because an
 * order-dependent guess would silently pick someone's entry point for them. A diagram consisting of
 * exactly one enumeration keeps its special enum-root form.
 *
 * Elements the root cannot reach are no failure — not wired up yet is a normal intermediate state,
 * kept as unreferenced `$defs` entries. Refused is only a root that is itself embedded by a
 * relation, since it cannot both start the record and sit inside another element (`misdirected`).
 */
export const resolveRootElement = (diagram: DatastructureDiagram): RootResolution => {
  const elements = elementsOf(diagram)
  if (elements.length === 0) return { kind: 'empty' }

  const nonEnum = elements.filter(e => e.type !== 'enumeration')
  if (nonEnum.length === 0) {
    if (elements.length === 1) return { kind: 'enum', root: elements[0] }
    return { kind: 'invalid', failure: { code: 'ambiguousRoot', candidateNames: namesOf(elements) } }
  }

  const root = designatedRoot(nonEnum) ?? derivedRoot(nonEnum, diagram)
  if ('failure' in root) return { kind: 'invalid', failure: root.failure }

  const misdirected = findRelationEmbeddingRoot(diagram, root.element.id)
  if (misdirected) return { kind: 'invalid', failure: { code: 'misdirected', ...misdirected } }

  return { kind: 'class', root: root.element }
}

type RootPick = { element: DatastructureElement } | { failure: RootResolutionFailure }

/** The user-designated root, if any. Several flags (corrupt persisted state) are ambiguous. */
const designatedRoot = (nonEnum: DatastructureElement[]): RootPick | null => {
  const flagged = nonEnum.filter(e => e.isRoot === true)
  if (flagged.length === 0) return null
  if (flagged.length > 1) return { failure: { code: 'ambiguousRoot', candidateNames: namesOf(flagged) } }
  return { element: flagged[0] }
}

/** The containment-derived root: strictly the single non-embedded class. */
const derivedRoot = (nonEnum: DatastructureElement[], diagram: DatastructureDiagram): RootPick => {
  const containedIds = collectContainedIds(diagram)
  const candidates = nonEnum.filter(e => !containedIds.has(e.id))
  if (candidates.length === 0) return { failure: { code: 'noRoot' } }
  if (candidates.length > 1) {
    return { failure: { code: 'ambiguousRoot', candidateNames: namesOf(candidates) } }
  }
  return { element: candidates[0] }
}
