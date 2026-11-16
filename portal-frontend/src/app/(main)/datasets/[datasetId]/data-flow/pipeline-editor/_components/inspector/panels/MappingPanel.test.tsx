import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import type { DatastructureVersion } from '@/types/datastructures'

import type { MappingNodeData } from '../../../_types/nodes'
import type { MappingConfig } from '../../mapping-editor/_types'
import { emptyMappingConfig } from '../../mapping-editor/_types'
import { MappingPanel } from './MappingPanel'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/',
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const activePipeline = vi.hoisted(() => ({ value: { pipeline: null, selectedNode: null } as unknown }))
vi.mock('../../../_hooks/use-active-pipeline', () => ({
  useActivePipeline: () => activePipeline.value,
}))

vi.mock('sonner', () => ({
  toast: { warning: vi.fn(), error: vi.fn(), success: vi.fn() },
}))

vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({ hasPermission: () => true, hasScopedPermission: () => false }),
}))

vi.mock('@/app/services/api/datasets/clientRequests', () => ({
  useGetDataset: () => ({ data: undefined, isPending: false }),
}))

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: () => ({ data: undefined, isFetching: false }),
}))

vi.mock('@/hooks/use-query-params', () => ({
  useQueryParams: () => ({ getApiRequestParams: () => new URLSearchParams() }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: vi.fn(),
}))

const SOURCE = {
  datastructureId: '3f2504e0-4f89-11d3-9a0c-0305e82c3301',
  versionId: 'version-1',
  name: 'Sensor Reading',
  versionNumber: '1.0.0',
  status: 'DRAFT',
  field: 'reading',
  urn: 'urn:core:platform:civitas:datastructure:common:3f2504e0-4f89-11d3-9a0c-0305e82c3301:1.0.0',
}

const TARGET = {
  datastructureId: '7c9e6679-7425-40de-944b-e07fc1f90ae7',
  versionId: 'version-2',
  name: 'Observation',
  versionNumber: '2.1.0',
  status: 'AVAILABLE',
  field: 'result',
  urn: 'urn:core:platform:civitas:datastructure:common:7c9e6679-7425-40de-944b-e07fc1f90ae7:2.1.0',
}

const versionOf = (structure: typeof SOURCE) =>
  ({
    id: structure.versionId,
    version: structure.versionNumber,
    dataStructureVersionStatus: structure.status,
    modelUrn: structure.urn,
    dataStructure: { id: structure.datastructureId, name: structure.name },
    model: {
      $id: 'urn:example',
      title: structure.name,
      type: 'object',
      properties: { thing: { $ref: '#/$defs/Thing' } },
      $defs: { Thing: { type: 'object', properties: { [structure.field]: { type: 'string' } } } },
    },
    styles: null,
  }) as unknown as DatastructureVersion

const mappingNode = (mappingConfig: MappingConfig): MappingNodeData => ({
  label: 'Sensor to Observation',
  configured: true,
  sourceDatastructureId: SOURCE.datastructureId,
  sourceVersionId: SOURCE.versionId,
  targetDatastructureId: TARGET.datastructureId,
  targetVersionId: TARGET.versionId,
  mappingConfig,
})

const openEditorAndApply = async (data: MappingNodeData) => {
  const onUpdate = vi.fn()
  render(<MappingPanel data={data} onUpdate={onUpdate} isLocked={false} />)
  await userEvent.click(screen.getByRole('button', { name: 'openMappingEditor' }))
  await userEvent.click(await screen.findByRole('button', { name: 'actions.apply' }))
  return onUpdate.mock.calls[0][0].mappingConfig as MappingConfig
}

/** A target imported from the standard Datastream structure, reduced to one field of each kind. */
const datastreamTargetVersion = () =>
  ({
    ...versionOf(TARGET),
    model: {
      $id: 'urn:example',
      title: 'Datastream',
      type: 'object',
      properties: { datastream: { $ref: '#/$defs/Datastream' } },
      $defs: {
        Datastream: {
          type: 'object',
          properties: {
            name: { type: 'string' },
            properties: { $ref: '#/$defs/DatastreamProperties' },
            Sensor: { $ref: '#/$defs/Sensor' },
            Observations: { type: 'array', items: { $ref: '#/$defs/Observation' } },
          },
          required: ['name', 'properties'],
        },
        DatastreamProperties: {
          type: 'object',
          properties: { reference: { type: 'string' }, thingReference: { type: 'string' } },
          required: ['reference', 'thingReference'],
        },
        Sensor: { type: 'object', properties: { name: { type: 'string' } }, required: ['name'] },
        Observation: { type: 'object', properties: { result: { type: 'string' } }, required: ['result'] },
      },
    },
  }) as unknown as DatastructureVersion

beforeEach(() => {
  activePipeline.value = { pipeline: null, selectedNode: null }
  vi.mocked(useGetDatastructureVersion).mockImplementation(({ datastructureId }) => {
    const structure = datastructureId === TARGET.datastructureId ? TARGET : SOURCE
    return { data: { data: versionOf(structure) } } as unknown as ReturnType<typeof useGetDatastructureVersion>
  })
})

describe('opening the Mapping editor from the Mapping node', () => {
  it('passes the source and target selected on the node to the Mapping editor', async () => {
    const saved = await openEditorAndApply(mappingNode(emptyMappingConfig()))
    expect(saved).toMatchObject({ source: SOURCE.urn, target: TARGET.urn })
  })

  it('opens the Mapping editor with the mapping saved on the node', async () => {
    const fields = { '$.result': '$.reading' }
    const saved = await openEditorAndApply(mappingNode({ fields, positions: {} }))
    expect(saved.fields).toEqual(fields)
  })
})

describe('Mapping node in a locked panel', () => {
  it('disables editing but keeps the Mapping editor available', () => {
    render(<MappingPanel data={mappingNode(emptyMappingConfig())} onUpdate={vi.fn()} isLocked />)

    expect(screen.getByLabelText('name')).toBeDisabled()
    expect(screen.getByRole('button', { name: /Sensor Reading/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /Observation/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'openMappingEditor' })).toBeEnabled()
  })

  it('opens the Mapping editor without Apply', async () => {
    render(<MappingPanel data={mappingNode(emptyMappingConfig())} onUpdate={vi.fn()} isLocked />)

    await userEvent.click(screen.getByRole('button', { name: 'openMappingEditor' }))

    expect(await screen.findByRole('button', { name: 'actions.close' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'actions.apply' })).not.toBeInTheDocument()
  })
})

describe('Data structure selection of the Mapping node', () => {
  it('shows the version of the selected Data structure', () => {
    render(<MappingPanel data={mappingNode(emptyMappingConfig())} onUpdate={vi.fn()} isLocked={false} />)

    expect(screen.getByRole('button', { name: /Sensor Reading/ })).toHaveTextContent(SOURCE.versionNumber)
    expect(screen.getByRole('button', { name: /Observation/ })).toHaveTextContent(TARGET.versionNumber)
  })

  it('shows the version status as text in the selection button', () => {
    render(<MappingPanel data={mappingNode(emptyMappingConfig())} onUpdate={vi.fn()} isLocked={false} />)

    const sourceButton = screen.getByRole('button', { name: /Sensor Reading/ })
    expect(sourceButton).toHaveTextContent('1.0.0 · DRAFT')
    expect(within(sourceButton).queryByTestId('statusBadge')).not.toBeInTheDocument()
  })

  it('shows the version status of source and target as badges in the details', () => {
    render(<MappingPanel data={mappingNode(emptyMappingConfig())} onUpdate={vi.fn()} isLocked={false} />)

    const statusBadgeOf = (label: string) =>
      within(screen.getByText(label).parentElement as HTMLElement).getByTestId('statusBadge')
    expect(statusBadgeOf('inputStatus')).toHaveTextContent('status.DRAFT')
    expect(statusBadgeOf('outputStatus')).toHaveTextContent('status.AVAILABLE')
  })
})

describe('required markers for the FROST sink behind the Mapping node', () => {
  // The Mapping node feeds a FROST sink with the Datastream port. The panel finds that sink by the
  // outgoing pipeline edge, and the editor activates the create fields from the incoming mapping
  // edges of the target. Both directions must hold for the markers to change.
  beforeEach(() => {
    activePipeline.value = {
      pipeline: {
        nodes: [
          { id: 'mapping-1', type: 'mapping', data: {} },
          { id: 'sink-1', type: 'frost', data: { entityType: 'frost', port: 'Datastream' } },
        ],
        edges: [{ id: 'edge-1', source: 'mapping-1', target: 'sink-1' }],
      },
      selectedNode: { id: 'mapping-1' },
    }
    vi.mocked(useGetDatastructureVersion).mockImplementation(({ datastructureId }) => {
      const version = datastructureId === TARGET.datastructureId ? datastreamTargetVersion() : versionOf(SOURCE)
      return { data: { data: version } } as unknown as ReturnType<typeof useGetDatastructureVersion>
    })
  })

  const openEditorWith = async (fields: Record<string, string>) => {
    render(<MappingPanel data={mappingNode({ fields, positions: {} })} onUpdate={vi.fn()} isLocked={false} />)
    await userEvent.click(screen.getByRole('button', { name: 'openMappingEditor' }))
    await screen.findByRole('button', { name: 'actions.apply' })
  }

  it('marks only the references when the Mapping appends Observations', async () => {
    await openEditorWith({
      '$.properties.reference': '$.reading',
      '$.properties.thingReference': '$.reading',
      '$.Observations[].result': '$.reading',
    })

    // reference and thingReference; name, Sensor.name and result need a create or an Observation.
    expect(await screen.findAllByLabelText('required')).toHaveLength(3)
  })

  it('marks the create fields when the Mapping can create the Datastream', async () => {
    await openEditorWith({
      '$.properties.reference': '$.reading',
      '$.properties.thingReference': '$.reading',
      '$.name': '$.reading',
    })

    // reference, thingReference, name and the Sensor name that the create needs.
    expect(await screen.findAllByLabelText('required')).toHaveLength(4)
  })
})
