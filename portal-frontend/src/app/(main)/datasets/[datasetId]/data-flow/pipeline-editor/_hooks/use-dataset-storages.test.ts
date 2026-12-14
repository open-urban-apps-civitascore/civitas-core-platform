import { renderHook } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetDataSinks } from '@/app/services/api/datasets/datasinks/clientRequests'
import {
  type DataSink,
  DATASINK_STATUS,
  DATASINK_TYPES,
  type DataSinkStatus,
  type DataSinkType,
} from '@/types/datasinks'

import { PIPELINE_NODE_TYPES } from '../_types/pipeline'
import { useDatasetStorages } from './use-dataset-storages'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  useGetDataSinks: vi.fn(),
}))

const storage = (type: DataSinkType, status: DataSinkStatus = DATASINK_STATUS.PROVISIONED): DataSink => ({
  id: `${type}-storage`,
  dataSetId: 'dataset-1',
  name: `Test Storage ${type}`,
  pipelineIds: [],
  dataSinkType: type,
  status,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: { tables: [], entityTypes: [] },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

const mockDataSinks = (dataSinks: DataSink[]) =>
  vi
    .mocked(useGetDataSinks)
    .mockReturnValue({ data: { data: dataSinks }, isLoading: false, isSuccess: true } as unknown as ReturnType<
      typeof useGetDataSinks
    >)

beforeEach(() => {
  vi.clearAllMocks()
  mockDataSinks([])
})

describe('useDatasetStorages', () => {
  it('reports the storage list as loaded once it is loaded', () => {
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.isLoaded).toBe(true)
  })

  it.each([
    ['while it loads', { data: undefined, isLoading: true, isError: false }],
    ['after its first load failed', { data: undefined, isLoading: false, isError: true }],
  ])('reports the storage list as not loaded %s', (_case, queryState) => {
    vi.mocked(useGetDataSinks).mockReturnValue(queryState as unknown as ReturnType<typeof useGetDataSinks>)
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.isLoaded).toBe(false)
    expect(result.current.dataSinks).toEqual([])
  })

  it('keeps the storage list loaded when a background refetch fails', () => {
    const frost = storage(DATASINK_TYPES.FROST)
    vi.mocked(useGetDataSinks).mockReturnValue({
      data: { data: [frost] },
      isLoading: false,
      isSuccess: false,
      isError: true,
    } as unknown as ReturnType<typeof useGetDataSinks>)
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.isLoaded).toBe(true)
    expect(result.current.dataSinks).toEqual([frost])
  })

  it('reads the Data storages of the editor Dataset', () => {
    mockDataSinks([storage(DATASINK_TYPES.POSTGIS)])
    renderHook(() => useDatasetStorages())
    expect(useGetDataSinks).toHaveBeenCalledWith('dataset-1')
  })

  it('resolves a sink node to the storage of its type', () => {
    const postgis = storage(DATASINK_TYPES.POSTGIS)
    mockDataSinks([storage(DATASINK_TYPES.FROST), postgis])
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.dataSinkOfNode({ type: PIPELINE_NODE_TYPES.GeoPersistence })).toBe(postgis)
  })

  it('never offers a storage that is not in this Dataset list (#2696)', () => {
    // Only this Dataset's storages reach the hook via useGetDataSinks(datasetId); a type the list does
    // not contain resolves to undefined, so another Dataset's storage can never be offered.
    mockDataSinks([storage(DATASINK_TYPES.FROST)])
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.dataSinkOfNode({ type: PIPELINE_NODE_TYPES.GeoPersistence })).toBeUndefined()
  })

  it('resolves a non-sink node to undefined', () => {
    mockDataSinks([storage(DATASINK_TYPES.POSTGIS)])
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.dataSinkOfNode({ type: PIPELINE_NODE_TYPES.Start })).toBeUndefined()
  })

  it('activeDataSinkOfType skips a storage scheduled for deletion', () => {
    mockDataSinks([storage(DATASINK_TYPES.POSTGIS, DATASINK_STATUS.SCHEDULED_FOR_DELETION)])
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.activeDataSinkOfType(DATASINK_TYPES.POSTGIS)).toBeUndefined()
  })

  it('exposes the Dataset storages as a stable list', () => {
    const sinks = [storage(DATASINK_TYPES.POSTGIS)]
    mockDataSinks(sinks)
    const { result } = renderHook(() => useDatasetStorages())
    expect(result.current.dataSinks).toEqual(sinks)
    expect(result.current.isLoading).toBe(false)
  })
})
