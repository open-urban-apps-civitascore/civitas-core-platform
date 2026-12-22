import { render } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { type DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'

import type { GeoPersistenceNodeData, NgsiLdNodeData } from '../../_types/nodes'
import { GeoPersistenceSublabel } from './GeoPersistenceSublabel'

const { mockStorages } = vi.hoisted(() => ({ mockStorages: { dataSinks: [] as DataSink[] } }))
vi.mock('../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => mockStorages,
}))

const geoStorage = {
  id: 'sink-geo',
  dataSetId: 'dataset-1',
  name: 'Test Storage 1',
  pipelineIds: [],
  dataSinkType: DATASINK_TYPES.POSTGIS,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: {
    tables: [
      {
        id: 'table-1',
        dataSetId: 'dataset-1',
        dataSinkId: 'sink-geo',
        name: 'roads',
        element: 'urn:test:element:roads',
        status: DATASINK_STATUS.PROVISIONED,
        inUseByLayer: false,
        createdAt: '2026-01-01T00:00:00',
        modifiedAt: '2026-01-01T00:00:00',
      },
    ],
    entityTypes: [],
  },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
} satisfies DataSink

const geoNode = (tableId: string): GeoPersistenceNodeData => ({
  label: 'Geospatial Data storage',
  configured: tableId !== '',
  entityType: 'persistence',
  tableId,
})

describe('GeoPersistenceSublabel', () => {
  beforeEach(() => {
    mockStorages.dataSinks = [geoStorage]
  })

  it('shows the name of the chosen table', () => {
    const { container } = render(<GeoPersistenceSublabel data={geoNode('table-1')} />)
    expect(container).toHaveTextContent('roads')
  })

  it.each([
    ['no table is chosen', geoNode('')],
    ['the storage no longer has the table', geoNode('table-removed')],
  ])('shows nothing while %s', (_case, data) => {
    const { container } = render(<GeoPersistenceSublabel data={data} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('shows nothing without a Geospatial storage', () => {
    mockStorages.dataSinks = []
    const { container } = render(<GeoPersistenceSublabel data={geoNode('table-1')} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('shows nothing for a node of another type', () => {
    const ngsiLdNode: NgsiLdNodeData = {
      label: 'NGSI-LD',
      configured: true,
      entityType: 'ngsiLd',
      entityTypeId: 'et-1',
    }
    const { container } = render(<GeoPersistenceSublabel data={ngsiLdNode} />)
    expect(container).toBeEmptyDOMElement()
  })
})
