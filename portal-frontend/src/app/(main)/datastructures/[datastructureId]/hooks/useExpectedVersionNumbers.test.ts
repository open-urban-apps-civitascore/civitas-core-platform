import { renderHook } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import {
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_TYPES,
  type DatastructureVersion,
  type DatastructureVersionSummary,
} from '@/types/datastructures'

import { type NewVersionIncrement, useExpectedVersionNumbers } from './useExpectedVersionNumbers'

const DATASTRUCTURE_ID = 'ds-1'

const summaryOf = (id: string, version: string | null): DatastructureVersionSummary => ({
  id,
  version,
  description: null,
  dataStructureVersionStatus: DATASTRUCTURE_STATUS_TYPES.DRAFT,
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureId: DATASTRUCTURE_ID,
})

const createdVersionOf = (id: string, version: string): DatastructureVersion => ({
  ...summaryOf(id, version),
  modelName: 'School',
  model: null,
  styles: null,
  dataStructure: { id: DATASTRUCTURE_ID, name: 'School', type: DATASTRUCTURE_TYPES.CUSTOM },
})

const savedVersions = [summaryOf('v2', '2.0.0'), summaryOf('draft', null), summaryOf('v1', '1.0.0')]

const renderNumbers = (
  newVersionIncrements: NewVersionIncrement[],
  loadedVersions: Record<string, DatastructureVersion> = {},
  pendingServerIds = new Set<string>(),
  sortedVersions = savedVersions,
) =>
  renderHook(() =>
    useExpectedVersionNumbers({
      sortedVersions,
      loadedVersions,
      pendingServerIds,
      newVersionIncrements,
    }),
  ).result.current

describe('useExpectedVersionNumbers', () => {
  it('gives each new tab its expected number in the order the tabs were started', () => {
    const { expectedNumberById } = renderNumbers([
      { id: 'new-1', versionIncrement: 'MINOR' },
      { id: 'new-2', versionIncrement: 'MAJOR' },
      { id: 'new-3', versionIncrement: 'MINOR' },
    ])

    expect([...expectedNumberById]).toEqual([
      ['new-1', '2.1.0'],
      ['new-2', '3.0.0'],
      ['new-3', '3.1.0'],
    ])
  })

  it('gives the next numbers after the saved versions and the new tabs', () => {
    expect(renderNumbers([]).nextVersionNumbers).toEqual({ major: '3.0.0', minor: '2.1.0' })
    expect(renderNumbers([{ id: 'new-1', versionIncrement: 'MAJOR' }]).nextVersionNumbers).toEqual({
      major: '4.0.0',
      minor: '3.1.0',
    })
  })

  it('counts a created version that the version list does not contain yet', () => {
    const { expectedNumberById } = renderNumbers(
      [{ id: 'new-1', versionIncrement: 'MINOR' }],
      { 'server-1': createdVersionOf('server-1', '2.1.0') },
      new Set(['server-1']),
    )

    expect(expectedNumberById.get('new-1')).toBe('2.2.0')
  })

  describe('isFirstVersion', () => {
    it('is true without a saved, created or new version', () => {
      expect(renderNumbers([], {}, new Set(), []).isFirstVersion).toBe(true)
    })

    it('is false with a saved version', () => {
      expect(renderNumbers([]).isFirstVersion).toBe(false)
    })

    it('is false with a new tab', () => {
      expect(renderNumbers([{ id: 'new-1', versionIncrement: 'MAJOR' }], {}, new Set(), []).isFirstVersion).toBe(false)
    })

    it('is false with a created version that the version list does not contain yet', () => {
      const { isFirstVersion } = renderNumbers(
        [],
        { 'server-1': createdVersionOf('server-1', '1.0.0') },
        new Set(['server-1']),
        [],
      )

      expect(isFirstVersion).toBe(false)
    })
  })
})
