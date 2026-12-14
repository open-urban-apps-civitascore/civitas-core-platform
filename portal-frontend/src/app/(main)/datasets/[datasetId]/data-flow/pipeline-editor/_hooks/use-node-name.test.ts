import { renderHook } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { DataSink } from '@/types/datasinks'

import type { PipelineNode } from '../_types/pipeline'
import { PIPELINE_NODE_TYPES } from '../_types/pipeline'
import { useNodeName } from './use-node-name'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

// dataSinkOfNode reads this mutable storage, so a later invocation of the same callback sees a rename.
let storageOfNode: DataSink | undefined
vi.mock('./use-dataset-storages', () => ({
  useDatasetStorages: () => ({ dataSinkOfNode: () => storageOfNode }),
}))

const storage = (name: string): DataSink => ({ id: 'storage-1', name, dataSinkType: 'POSTGIS' }) as unknown as DataSink

// useNodeName only reads `type` and `data.label`; the cast keeps the fixtures to those two fields.
const node = (type: PipelineNode['type'], label: string) =>
  ({ type, data: { label } }) as unknown as Pick<PipelineNode, 'type' | 'data'>

const geoNode = node(PIPELINE_NODE_TYPES.GeoPersistence, 'ignored for a sink node')

beforeEach(() => {
  storageOfNode = undefined
})

describe('useNodeName', () => {
  it('names a sink node by the Data storage of its type', () => {
    storageOfNode = storage('Test Storage 1')
    const { result } = renderHook(() => useNodeName())
    expect(result.current(geoNode)).toBe('Test Storage 1')
  })

  it('follows a storage rename on the next read', () => {
    storageOfNode = storage('Test Storage 1')
    const { result } = renderHook(() => useNodeName())
    expect(result.current(geoNode)).toBe('Test Storage 1')

    storageOfNode = storage('Renamed Storage')
    expect(result.current(geoNode)).toBe('Renamed Storage')
  })

  it('falls back to the translated type name while the Dataset has no storage of the type', () => {
    const { result } = renderHook(() => useNodeName())
    expect(result.current(geoNode)).toBe('nodeTypes.geoPersistence')
  })

  it('uses the own label of a node with an editable label', () => {
    const { result } = renderHook(() => useNodeName())
    expect(result.current(node(PIPELINE_NODE_TYPES.Mapping, 'My Mapping'))).toBe('My Mapping')
  })

  it('uses the translated type name of a node without an editable label', () => {
    const { result } = renderHook(() => useNodeName())
    expect(result.current(node(PIPELINE_NODE_TYPES.Cron, 'ignored'))).toBe('nodeTypes.cronTrigger')
  })
})
