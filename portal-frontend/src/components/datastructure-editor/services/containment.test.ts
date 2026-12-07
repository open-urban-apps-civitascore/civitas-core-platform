import { describe, expect, it } from 'vitest'

import type { DatastructureDiagram } from '../types/diagram'
import type { DatastructureElement, Relationship } from '../types/elements'
import {
  classifyStructuralEdge,
  collectCollapsedBranches,
  collectContainedIds,
  collectParentIds,
  collectPartsByContainer,
  findRequiredSelfComposition,
  isManyMultiplicity,
  parseMultiplicity,
  resolveRootElement,
} from './containment'

const relationship = (over: Partial<Relationship> & Pick<Relationship, 'type' | 'source' | 'target'>) =>
  ({ id: `${over.type}-${over.source}-${over.target}`, ...over }) as Relationship

const edge = (rel: Relationship) => ({
  id: rel.id,
  source: rel.source,
  target: rel.target,
  data: { relationship: rel },
})

const diagram = (edges: ReturnType<typeof edge>[]): DatastructureDiagram =>
  ({ edges }) as unknown as DatastructureDiagram

const element = (id: string, name: string, type: DatastructureElement['type'] = 'class') =>
  ({
    id,
    name,
    type,
    ...(type === 'enumeration' ? { literals: [] } : { attributes: [], operations: [] }),
  }) as DatastructureElement

describe('classifyStructuralEdge', () => {
  it('orients composition with the container at the target', () => {
    const c = classifyStructuralEdge(
      relationship({
        type: 'composition',
        source: 'part',
        target: 'whole',
        sourceRole: 'parts',
        sourceMultiplicity: '*',
      }),
    )
    expect(c).toEqual({ containerId: 'whole', partId: 'part', role: 'parts', multiplicity: '*', isMany: true })
  })

  it('returns null for every out-of-scope and non-structural type', () => {
    for (const type of ['association', 'aggregation', 'inheritance', 'realization', 'dependency'] as const) {
      expect(classifyStructuralEdge(relationship({ type, source: 'a', target: 'b' }))).toBeNull()
    }
  })
})

describe('parseMultiplicity / isManyMultiplicity', () => {
  it('parses bounds and treats >1 upper as many', () => {
    expect(parseMultiplicity('*')).toEqual({ lower: 0, upper: Infinity })
    expect(parseMultiplicity('1..5')).toEqual({ lower: 1, upper: 5 })
    expect(parseMultiplicity(undefined)).toEqual({ lower: 1, upper: 1 })
    expect(isManyMultiplicity('2..5')).toBe(true)
    expect(isManyMultiplicity('0..1')).toBe(false)
    expect(isManyMultiplicity('*')).toBe(true)
  })

  it('falls back to the UML default for blank or whitespace-only input instead of 0..0', () => {
    expect(parseMultiplicity('')).toEqual({ lower: 1, upper: 1 })
    expect(parseMultiplicity('   ')).toEqual({ lower: 1, upper: 1 })
  })

  it('treats bounded collections (not just *) as many', () => {
    expect(isManyMultiplicity('2')).toBe(true)
    expect(isManyMultiplicity('1..5')).toBe(true)
    expect(isManyMultiplicity('1')).toBe(false)
  })
})

describe('collectContainedIds', () => {
  it('embeds the part side of every structural edge and inheritance parents', () => {
    const d = diagram([
      edge(relationship({ type: 'composition', source: 'part', target: 'whole' })),
      edge(relationship({ type: 'inheritance', source: 'sub', target: 'parent' })),
      // Out-of-scope edges (association, aggregation) carry no containment and embed nothing.
      edge(relationship({ type: 'association', source: 'order', target: 'item' })),
      edge(relationship({ type: 'aggregation', source: 'wheel', target: 'car' })),
    ])
    const contained = collectContainedIds(d)
    expect([...contained].sort()).toEqual(['parent', 'part'])
  })
})

describe('a class that contains itself', () => {
  const selfComposition = edge(relationship({ type: 'composition', source: 'folder', target: 'folder' }))

  it('is not embedded by that', () => {
    expect(collectContainedIds(diagram([selfComposition])).size).toBe(0)
  })

  it('resolves as the root, also when it is designated', () => {
    const folder = element('folder', 'Folder')
    const designated = { ...folder, isRoot: true } as DatastructureElement
    const fullDiagram = (el: DatastructureElement) =>
      ({ nodes: [{ id: el.id, data: { element: el } }], edges: [selfComposition] }) as unknown as DatastructureDiagram

    expect(resolveRootElement(fullDiagram(folder))).toEqual({ kind: 'class', root: folder })
    expect(resolveRootElement(fullDiagram(designated))).toEqual({ kind: 'class', root: designated })
  })
})

describe('findRequiredSelfComposition', () => {
  const folderDiagram = (sourceMultiplicity?: string) =>
    ({
      nodes: [{ id: 'folder', data: { element: element('folder', 'Folder') } }],
      edges: [edge(relationship({ type: 'composition', source: 'folder', target: 'folder', sourceMultiplicity }))],
    }) as unknown as DatastructureDiagram

  it.each([undefined, '1', '1..*'])('names a class that contains itself as a required part (%s)', multiplicity => {
    expect(findRequiredSelfComposition(folderDiagram(multiplicity))).toBe('Folder')
  })

  it.each(['0..1', '*', '0..*'])('accepts a class that contains itself optionally (%s)', multiplicity => {
    expect(findRequiredSelfComposition(folderDiagram(multiplicity))).toBeNull()
  })

  it('ignores a required part of another class', () => {
    const d = diagram([edge(relationship({ type: 'composition', source: 'room', target: 'house' }))])

    expect(findRequiredSelfComposition(d)).toBeNull()
  })
})

describe('collectCollapsedBranches', () => {
  const composition = (part: string, whole: string) =>
    edge(relationship({ type: 'composition', source: part, target: whole }))
  const collapsed = (...containerIds: string[]) => new Set(containerIds)

  it('hides the parts on every level below a collapsed container and counts them there', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('room', 'house'), composition('door', 'room'), composition('roof', 'house')]),
      collapsed('house'),
    )

    expect([...branches.hiddenIds].sort()).toEqual(['door', 'roof', 'room'])
    expect([...branches.countByContainerId]).toEqual([['house', 3]])
  })

  it('hides only the branch of the collapsed container', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('room', 'house'), composition('door', 'room')]),
      collapsed('room'),
    )

    expect([...branches.hiddenIds]).toEqual(['door'])
    expect([...branches.countByContainerId]).toEqual([['room', 1]])
  })

  it('counts only at the shown container when a collapsed one is hidden below it', () => {
    // The inner container comes first.
    const branches = collectCollapsedBranches(
      diagram([composition('door', 'room'), composition('room', 'house')]),
      collapsed('room', 'house'),
    )

    expect([...branches.countByContainerId]).toEqual([['house', 2]])
  })

  it('counts a part of two collapsed containers at both', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('address', 'person'), composition('address', 'shop')]),
      collapsed('person', 'shop'),
    )

    expect(branches.countByContainerId).toEqual(
      new Map([
        ['person', 1],
        ['shop', 1],
      ]),
    )
  })

  it('counts a part that another collapsed container hides at the expanded one and names that container', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('address', 'person'), composition('address', 'shop'), composition('street', 'address')]),
      collapsed('person'),
    )

    expect([...branches.hiddenIds].sort()).toEqual(['address', 'street'])
    expect(branches.countByContainerId).toEqual(
      new Map([
        ['person', 2],
        ['shop', 2],
      ]),
    )
    expect([...branches.hidingIdsByContainerId]).toEqual([['shop', ['person']]])
  })

  it('counts a direct part at the expanded container when a collapsed part of it also contains that part', () => {
    // The observation contains the sensor and the station, the station also contains the sensor.
    const branches = collectCollapsedBranches(
      diagram([
        composition('sensor', 'observation'),
        composition('station', 'observation'),
        composition('sensor', 'station'),
      ]),
      collapsed('station'),
    )

    expect([...branches.hiddenIds]).toEqual(['sensor'])
    expect(branches.countByContainerId).toEqual(
      new Map([
        ['station', 1],
        ['observation', 1],
      ]),
    )
    expect([...branches.hidingIdsByContainerId]).toEqual([['observation', ['station']]])
  })

  it('names no hiding container for an expanded container whose parts are all shown', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('room', 'house'), composition('door', 'room')]),
      collapsed('room'),
    )

    expect(branches.hidingIdsByContainerId.size).toBe(0)
  })

  it('counts a part reached on two ways once', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('a', 'root'), composition('b', 'root'), composition('leaf', 'a'), composition('leaf', 'b')]),
      collapsed('root'),
    )

    expect(branches.countByContainerId.get('root')).toBe(3)
  })

  it('keeps one container of a cycle shown', () => {
    const branches = collectCollapsedBranches(
      diagram([composition('a', 'b'), composition('b', 'a')]),
      collapsed('a', 'b'),
    )

    expect(branches.hiddenIds.size).toBe(1)
    expect([...branches.countByContainerId.values()]).toEqual([1])
  })

  it('ignores relations other than composition and an element that contains itself', () => {
    const branches = collectCollapsedBranches(
      diagram([
        composition('folder', 'folder'),
        edge(relationship({ type: 'inheritance', source: 'sub', target: 'base' })),
        edge(relationship({ type: 'association', source: 'order', target: 'item' })),
      ]),
      collapsed('folder', 'base', 'order'),
    )

    expect(branches.hiddenIds.size).toBe(0)
    expect(branches.countByContainerId.size).toBe(0)
  })
})

describe('collectPartsByContainer', () => {
  it('lists the parts of each container without an element that contains itself', () => {
    const parts = collectPartsByContainer(
      diagram([
        edge(relationship({ type: 'composition', source: 'room', target: 'house' })),
        edge(relationship({ type: 'composition', source: 'roof', target: 'house' })),
        edge(relationship({ type: 'composition', source: 'folder', target: 'folder' })),
      ]),
    )

    expect(parts).toEqual(new Map([['house', ['room', 'roof']]]))
  })
})

describe('collectParentIds', () => {
  it('returns inheritance parents in edge order; ignores realization', () => {
    const d = diagram([
      edge(relationship({ type: 'inheritance', source: 'sub', target: 'a' })),
      edge(relationship({ type: 'realization', source: 'sub', target: 'b' })),
      edge(relationship({ type: 'inheritance', source: 'other', target: 'c' })),
    ])
    expect(collectParentIds(d, 'sub')).toEqual(['a'])
    expect(collectParentIds(d, 'other')).toEqual(['c'])
  })
})

describe('resolveRootElement', () => {
  const node = (el: DatastructureElement) => ({ id: el.id, data: { element: el } })
  const fullDiagram = (elements: DatastructureElement[], edges: ReturnType<typeof edge>[] = []): DatastructureDiagram =>
    ({ nodes: elements.map(node), edges }) as unknown as DatastructureDiagram

  it('resolves the single non-embedded class and reaches parts and inheritance parents', () => {
    const els = [element('r', 'Root'), element('p', 'Part'), element('b', 'Base')]
    const d = fullDiagram(els, [
      edge(relationship({ type: 'composition', source: 'p', target: 'r' })),
      edge(relationship({ type: 'inheritance', source: 'r', target: 'b' })),
    ])
    expect(resolveRootElement(d)).toEqual({ kind: 'class', root: els[0] })
  })

  it('reaches an element referenced only as an attribute type', () => {
    const status = element('e', 'Status', 'enumeration')
    const root = {
      ...element('r', 'Root'),
      attributes: [{ id: 'a1', name: 'status', type: { id: 'e' } }],
    } as DatastructureElement
    expect(resolveRootElement(fullDiagram([root, status]))).toEqual({ kind: 'class', root })
  })

  it('rejects several root candidates as ambiguous instead of picking one', () => {
    const d = fullDiagram([element('p', 'Parent'), element('s', 'Sub')])
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'ambiguousRoot', candidateNames: ['Parent', 'Sub'] },
    })
  })

  it('rejects a fully embedded (cyclic) diagram as having no root', () => {
    const d = fullDiagram(
      [element('a', 'A'), element('b', 'B')],
      [
        edge(relationship({ type: 'composition', source: 'a', target: 'b' })),
        edge(relationship({ type: 'composition', source: 'b', target: 'a' })),
      ],
    )
    expect(resolveRootElement(d)).toEqual({ kind: 'invalid', failure: { code: 'noRoot' } })
  })

  it('rejects two containers sharing a part as ambiguous', () => {
    const els = [element('r', 'Root'), element('p', 'Part'), element('x', 'Stray')]
    const d = fullDiagram(els, [
      edge(relationship({ type: 'composition', source: 'p', target: 'r' })),
      edge(relationship({ type: 'composition', source: 'p', target: 'x' })),
    ])
    // Part hangs under both Root and Stray, so nothing is fully unconnected — Stray itself is
    // still not reachable from Root and must be flagged.
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'ambiguousRoot', candidateNames: ['Root', 'Stray'] },
    })
  })

  it('rejects a sibling subclass of the root as a second candidate', () => {
    const els = [element('r', 'Root'), element('b', 'Base'), element('s', 'Sub')]
    const d = fullDiagram(els, [
      edge(relationship({ type: 'inheritance', source: 'r', target: 'b' })),
      edge(relationship({ type: 'inheritance', source: 's', target: 'b' })),
    ])
    // Both Root and Sub are non-embedded — ambiguous before reachability even matters.
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'ambiguousRoot', candidateNames: ['Root', 'Sub'] },
    })
  })

  it('accepts an isolated enumeration next to the root instead of refusing the diagram', () => {
    // The single class is the root whether or not anything is wired up to it; the enumeration is
    // simply not referenced yet, which is a normal state while modelling.
    const root = element('r', 'Root')
    expect(resolveRootElement(fullDiagram([root, element('e', 'Status', 'enumeration')]))).toEqual({
      kind: 'class',
      root,
    })
  })

  it('reports a composition drawn away from the root as misdirected', () => {
    const root = { ...element('r', 'Root'), isRoot: true } as DatastructureElement
    const other = element('o', 'Other')
    // Drawn root → other, so the diamond sits on Other and the root becomes its part.
    const d = fullDiagram([root, other], [edge(relationship({ type: 'composition', source: 'r', target: 'o' }))])
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'misdirected', name1: 'Root', name2: 'Other' },
    })
  })

  it('reports an inheritance that makes the root a superclass as misdirected', () => {
    const root = { ...element('r', 'Root'), isRoot: true } as DatastructureElement
    const other = element('o', 'Other')
    // Drawn other → root, so the root becomes the superclass and is merged into Other.
    const d = fullDiagram([root, other], [edge(relationship({ type: 'inheritance', source: 'o', target: 'r' }))])
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'misdirected', name1: 'Other', name2: 'Root' },
    })
  })

  it('accepts an island of correctly drawn relations that does not reach the root yet', () => {
    const root = { ...element('r', 'Root'), isRoot: true } as DatastructureElement
    const island = element('i', 'Island')
    const status = element('e', 'Status', 'enumeration')
    // The composition is correct (diamond at Island); only Island is not wired up to the root yet.
    const d = fullDiagram(
      [root, island, status],
      [edge(relationship({ type: 'composition', source: 'e', target: 'i' }))],
    )
    expect(resolveRootElement(d)).toEqual({ kind: 'class', root })
  })

  it('accepts the same two classes once the composition points at the root', () => {
    const root = { ...element('r', 'Root'), isRoot: true } as DatastructureElement
    const other = element('o', 'Other')
    const d = fullDiagram([root, other], [edge(relationship({ type: 'composition', source: 'o', target: 'r' }))])
    expect(resolveRootElement(d)).toEqual({ kind: 'class', root })
  })

  it('ignores an element wired up only by an out-of-scope edge', () => {
    const root = { ...element('r', 'Root'), isRoot: true } as DatastructureElement
    const other = element('o', 'Other')
    // Association carries no containment semantics, so Other can never be reached through it —
    // treating that as misdirected would leave the diagram permanently unsavable.
    const d = fullDiagram([root, other], [edge(relationship({ type: 'association', source: 'r', target: 'o' }))])
    expect(resolveRootElement(d)).toEqual({ kind: 'class', root })
  })

  it('keeps the single-enumeration diagram as an enum root, rejects several enums', () => {
    const status = element('e1', 'Status', 'enumeration')
    expect(resolveRootElement(fullDiagram([status]))).toEqual({ kind: 'enum', root: status })

    const enums = [status, element('e2', 'Kind', 'enumeration')]
    expect(resolveRootElement(fullDiagram(enums))).toEqual({
      kind: 'invalid',
      failure: { code: 'ambiguousRoot', candidateNames: ['Status', 'Kind'] },
    })
  })

  it('returns empty for a diagram without elements', () => {
    expect(resolveRootElement(fullDiagram([]))).toEqual({ kind: 'empty' })
  })

  it('lets the designated root (isRoot) resolve an otherwise ambiguous diagram', () => {
    const beta = element('b', 'Beta')
    // Alpha references Beta as an attribute type: Beta is reachable but not embedded, so both stay
    // root candidates. Only the isRoot flag breaks the otherwise-ambiguous tie.
    const alpha = {
      ...element('a', 'Alpha'),
      isRoot: true,
      attributes: [{ id: 'a1', name: 'beta', type: { id: 'b' } }],
    } as DatastructureElement
    const d = fullDiagram([alpha, beta])
    expect(resolveRootElement(d)).toEqual({ kind: 'class', root: alpha })
  })

  it('accepts an unconnected class alongside a designated root', () => {
    const alpha = { ...element('a', 'Alpha'), isRoot: true } as DatastructureElement
    const beta = element('b', 'Beta')
    // Without the flag these two would be an ambiguous derivation; the designation states the entry
    // point, and Beta is then a work-in-progress rather than a reason to refuse the diagram.
    expect(resolveRootElement(fullDiagram([alpha, beta]))).toEqual({ kind: 'class', root: alpha })
  })

  it('rejects several designated roots (corrupt persisted state) as ambiguous', () => {
    const alpha = { ...element('a', 'Alpha'), isRoot: true } as DatastructureElement
    const beta = { ...element('b', 'Beta'), isRoot: true } as DatastructureElement
    expect(resolveRootElement(fullDiagram([alpha, beta]))).toEqual({
      kind: 'invalid',
      failure: { code: 'ambiguousRoot', candidateNames: ['Alpha', 'Beta'] },
    })
  })

  it('reports a designated root that is itself embedded as misdirected', () => {
    const part = { ...element('p', 'Part'), isRoot: true } as DatastructureElement
    const whole = element('w', 'Whole')
    // "Part is the entry point" and "Part is contained in Whole" contradict each other: Whole is
    // wired up yet cannot be reached from the designated root, so the edge points the wrong way.
    const d = fullDiagram([whole, part], [edge(relationship({ type: 'composition', source: 'p', target: 'w' }))])
    expect(resolveRootElement(d)).toEqual({
      kind: 'invalid',
      failure: { code: 'misdirected', name1: 'Part', name2: 'Whole' },
    })
  })
})
