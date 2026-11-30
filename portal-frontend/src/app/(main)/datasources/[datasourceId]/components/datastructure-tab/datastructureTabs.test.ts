import { describe, expect, it } from 'vitest'

import { buildDatastructureTabs, DEFAULT_TAB_KEY } from './datastructureTabs'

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
