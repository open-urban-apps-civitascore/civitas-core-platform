// mapDatasetToFormData.test.ts
import { describe, expect, it } from 'vitest'

import { type Dataset, DATASET_STATUS_TYPES } from '@/types/datasets'

import { mapDatasetToFormData, omitDatapoolId } from './mappers'

const dataset: Dataset = {
  id: 'd1',
  name: 'Dataset 1',
  description: 'Test description',
  createdAt: '2024-01-01T00:00:00Z',
  modifiedAt: '2024-01-02T00:00:00Z',
  createdBy: { id: 'u1', name: 'User 1' },
  openDataAccess: true,
  dataSetStatus: DATASET_STATUS_TYPES.DRAFT,
  pipelines: [],
  datapool: null,
}

describe('mapDatasetToFormData', () => {
  it('maps dataset fields to form data', () => {
    const result = mapDatasetToFormData(dataset)

    expect(result).toEqual({
      id: 'd1',
      name: 'Dataset 1',
      description: 'Test description',
      openDataAccess: true,
      dataSetStatus: DATASET_STATUS_TYPES.DRAFT,
      datapoolId: null,
    })
  })

  it('handles empty descriptions', () => {
    const result = mapDatasetToFormData({ ...dataset, description: '' })

    expect(result.description).toBe('')
  })
})

describe('omitDatapoolId', () => {
  it('removes datapoolId and keeps the other fields', () => {
    expect(omitDatapoolId({ id: 'd1', name: 'Dataset 1', datapoolId: 'pool-1' })).toEqual({
      id: 'd1',
      name: 'Dataset 1',
    })
  })

  it('removes datapoolId when it is null', () => {
    expect(omitDatapoolId({ id: 'd1', datapoolId: null })).toEqual({ id: 'd1' })
  })

  it('returns the payload unchanged when it has no datapoolId', () => {
    const payload: { id: string; name: string; datapoolId?: string } = { id: 'd1', name: 'Dataset 1' }
    expect(omitDatapoolId(payload)).toEqual({ id: 'd1', name: 'Dataset 1' })
  })
})
