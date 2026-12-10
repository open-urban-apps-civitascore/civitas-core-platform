import { describe, expect, it } from 'vitest'

import { VisualizationApiResponse } from '@/types/visualizations'

import { groupDashboardsByDataset } from './visualizations'

const dashboard = (id: string, dataSetId: string, dataSetName?: string): VisualizationApiResponse => ({
  id,
  name: id,
  visualizationType: 'DASHBOARD',
  dataSetId,
  dataSetName,
  externalDashboardId: null,
  active: true,
  syncFailed: false,
  standaloneMode: 1,
  showFilters: true,
  filterExpansion: 'DEFAULT',
  createdAt: '2026-11-05T10:00:00Z',
  modifiedAt: '2026-11-05T10:00:00Z',
})

describe('groupDashboardsByDataset', () => {
  it('returns no groups for no dashboards', () => {
    expect(groupDashboardsByDataset([])).toEqual([])
  })

  it('groups dashboards by dataset in the order the datasets first occur', () => {
    const a1 = dashboard('a1', 'dataset-a', 'Alpha')
    const b1 = dashboard('b1', 'dataset-b', 'Beta')
    const a2 = dashboard('a2', 'dataset-a', 'Alpha')

    expect(groupDashboardsByDataset([a1, b1, a2])).toEqual([
      { dataSetId: 'dataset-a', dataSetName: 'Alpha', dashboards: [a1, a2] },
      { dataSetId: 'dataset-b', dataSetName: 'Beta', dashboards: [b1] },
    ])
  })

  it('keeps a group without a dataset name', () => {
    const unnamed = dashboard('u1', 'dataset-u')

    expect(groupDashboardsByDataset([unnamed])).toEqual([
      { dataSetId: 'dataset-u', dataSetName: undefined, dashboards: [unnamed] },
    ])
  })
})
