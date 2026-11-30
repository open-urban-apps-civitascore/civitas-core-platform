import { describe, expect, it, vi } from 'vitest'

import { Datastructure, DatastructureVersionSummary } from '@/types/datastructures'

import {
  assignTabVersion,
  buildDatastructureTabs,
  buildDatastructureVersionMeta,
  DatastructureTabInfo,
  DEFAULT_TAB_KEY,
} from './datastructureTabs'

const createActions = () => ({
  setDefaultVersion: vi.fn(),
  setApiCallVersion: vi.fn(),
  rememberDatastructure: vi.fn(),
})

const defaultTab: DatastructureTabInfo = {
  versionKey: 'ds-1/v-1',
  datastructureId: 'ds-1',
  versionId: 'v-1',
  isDefault: true,
  apiCallIndexes: [2],
}

const apiCallTab: DatastructureTabInfo = {
  versionKey: 'ds-2/v-2',
  datastructureId: 'ds-2',
  versionId: 'v-2',
  isDefault: false,
  apiCallIndexes: [0, 1],
}

describe('assignTabVersion', () => {
  it('sets the default version on the default tab and leaves the API calls alone', () => {
    const actions = createActions()

    assignTabVersion(defaultTab, 'v-9', 'ds-9', actions)

    expect(actions.setDefaultVersion).toHaveBeenCalledWith('v-9', 'ds-9')
    expect(actions.setApiCallVersion).not.toHaveBeenCalled()
    expect(actions.rememberDatastructure).not.toHaveBeenCalled()
  })

  it('clears the default version on remove', () => {
    const actions = createActions()

    assignTabVersion(defaultTab, null, null, actions)

    expect(actions.setDefaultVersion).toHaveBeenCalledWith(null, null)
  })

  it('assigns the version to every API call of an API-call tab and remembers its Data structure', () => {
    const actions = createActions()

    assignTabVersion(apiCallTab, 'v-9', 'ds-9', actions)

    expect(actions.setApiCallVersion.mock.calls).toEqual([
      [0, 'v-9'],
      [1, 'v-9'],
    ])
    expect(actions.rememberDatastructure).toHaveBeenCalledWith('v-9', 'ds-9')
    expect(actions.setDefaultVersion).not.toHaveBeenCalled()
  })

  it('sets every API call of an API-call tab back to the default on remove', () => {
    const actions = createActions()

    assignTabVersion(apiCallTab, null, null, actions)

    expect(actions.setApiCallVersion.mock.calls).toEqual([
      [0, null],
      [1, null],
    ])
    expect(actions.rememberDatastructure).not.toHaveBeenCalled()
  })
})

const apiCall = (dataStructureVersionId: string | null) => ({ dataStructureVersionId })

describe('buildDatastructureTabs', () => {
  it('always starts with the default tab, even without an assigned Data structure', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: null,
      defaultVersionId: null,
      apiCalls: [],
      apiCallDataStructureIds: new Map(),
    })

    expect(tabs).toHaveLength(1)
    expect(tabs[0]).toMatchObject({ versionKey: DEFAULT_TAB_KEY, isDefault: true, apiCallIndexes: [] })
  })

  it('lists API calls without their own version under the default tab', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: 'ds-1',
      defaultVersionId: 'v-1',
      apiCalls: [apiCall(null), apiCall(null)],
      apiCallDataStructureIds: new Map(),
    })

    expect(tabs).toHaveLength(1)
    expect(tabs[0]).toMatchObject({ versionKey: 'ds-1/v-1', isDefault: true, apiCallIndexes: [0, 1] })
  })

  it('adds one tab per distinct API-call version, default first', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: 'ds-1',
      defaultVersionId: 'v-1',
      apiCalls: [apiCall(null), apiCall('v-2'), apiCall('v-3')],
      apiCallDataStructureIds: new Map([
        ['v-2', 'ds-2'],
        ['v-3', 'ds-3'],
      ]),
    })

    expect(tabs.map(tab => tab.versionKey)).toEqual(['ds-1/v-1', 'ds-2/v-2', 'ds-3/v-3'])
    expect(tabs[1]).toMatchObject({ datastructureId: 'ds-2', versionId: 'v-2', isDefault: false, apiCallIndexes: [1] })
  })

  it('deduplicates two API calls on the same version into one tab', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: 'ds-1',
      defaultVersionId: 'v-1',
      apiCalls: [apiCall('v-2'), apiCall('v-2')],
      apiCallDataStructureIds: new Map([['v-2', 'ds-2']]),
    })

    expect(tabs).toHaveLength(2)
    expect(tabs[1]).toMatchObject({ versionKey: 'ds-2/v-2', apiCallIndexes: [0, 1] })
  })

  it('merges an API call that picks the default version into the default tab', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: 'ds-1',
      defaultVersionId: 'v-1',
      apiCalls: [apiCall('v-1')],
      apiCallDataStructureIds: new Map([['v-1', 'ds-1']]),
    })

    expect(tabs).toHaveLength(1)
    expect(tabs[0]).toMatchObject({ versionKey: 'ds-1/v-1', apiCallIndexes: [0] })
  })

  it('skips an API-call version whose Data structure id is unknown', () => {
    const tabs = buildDatastructureTabs({
      defaultDatastructureId: 'ds-1',
      defaultVersionId: 'v-1',
      apiCalls: [apiCall('v-2')],
      apiCallDataStructureIds: new Map(),
    })

    expect(tabs).toHaveLength(1)
    expect(tabs[0].apiCallIndexes).toEqual([])
  })
})

const versionSummary = (
  id: string,
  dataStructureId: string,
  version: string | null,
  status: 'AVAILABLE' | 'DRAFT',
): DatastructureVersionSummary => ({
  id,
  dataStructureId,
  version,
  description: null,
  dataStructureVersionStatus: status,
  dataStructureVersionSource: 'OWN',
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
})

const datastructureWith = (id: string, name: string, versions: DatastructureVersionSummary[]): Datastructure => ({
  id,
  name,
  description: null,
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
  dataStructureVersions: versions,
})

describe('buildDatastructureVersionMeta', () => {
  it('names a version that an API call picked but the Data source has not saved yet', () => {
    const meta = buildDatastructureVersionMeta({
      datastructures: [datastructureWith('ds-3', 'Picked DS', [versionSummary('v-3', 'ds-3', '1.2.0', 'DRAFT')])],
      savedApiCallVersions: [],
    })

    expect(meta.get('ds-3/v-3')).toEqual({ name: 'Picked DS', version: '1.2.0', status: 'DRAFT' })
  })

  it('completes the default version with the listed values it does not know yet', () => {
    const meta = buildDatastructureVersionMeta({
      datastructures: [datastructureWith('ds-1', 'Default DS', [versionSummary('v-1', 'ds-1', '2.0.0', 'AVAILABLE')])],
      defaultVersion: { versionKey: 'ds-1/v-1', name: undefined, version: undefined, status: undefined },
      savedApiCallVersions: [],
    })

    expect(meta.get('ds-1/v-1')).toEqual({ name: 'Default DS', version: '2.0.0', status: 'AVAILABLE' })
  })

  it('takes version and status of a saved API-call assignment from the Data source', () => {
    const meta = buildDatastructureVersionMeta({
      datastructures: [datastructureWith('ds-2', 'Other DS', [versionSummary('v-2', 'ds-2', '1.0.0', 'DRAFT')])],
      savedApiCallVersions: [
        { apiCallId: 'a-2', dataStructureVersion: versionSummary('v-2', 'ds-2', '1.0.0', 'AVAILABLE') },
      ],
    })

    expect(meta.get('ds-2/v-2')).toEqual({ name: 'Other DS', version: '1.0.0', status: 'AVAILABLE' })
  })

  it('takes version and status of the saved default from the Data source when no Data structure is listed', () => {
    const meta = buildDatastructureVersionMeta({
      datastructures: [],
      defaultVersion: { versionKey: 'ds-1/v-1', name: undefined, version: undefined, status: undefined },
      savedDefaultVersion: versionSummary('v-1', 'ds-1', '2.0.0', 'AVAILABLE'),
      savedApiCallVersions: [],
    })

    expect(meta.get('ds-1/v-1')).toEqual({ name: undefined, version: '2.0.0', status: 'AVAILABLE' })
  })

  it('ignores the saved default once another default version is picked', () => {
    const meta = buildDatastructureVersionMeta({
      datastructures: [],
      defaultVersion: { versionKey: 'ds-9/v-9', name: undefined, version: undefined, status: undefined },
      savedDefaultVersion: versionSummary('v-1', 'ds-1', '2.0.0', 'AVAILABLE'),
      savedApiCallVersions: [],
    })

    expect(meta.get('ds-9/v-9')).toEqual({ name: undefined, version: undefined, status: undefined })
  })
})
