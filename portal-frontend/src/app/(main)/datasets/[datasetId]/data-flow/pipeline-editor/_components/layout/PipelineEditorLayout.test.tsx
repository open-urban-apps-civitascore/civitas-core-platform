import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, type Mock, vi } from 'vitest'

import { useGetDataset } from '@/app/services/api/datasets/clientRequests'
import { useGetDataSinks } from '@/app/services/api/datasets/datasinks/clientRequests'
import { useGetDatasources } from '@/app/services/api/datasources/clientRequests'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { useCreateMapping, useDeleteMapping, useUpdateMapping } from '@/app/services/api/mappings/clientRequests'
import {
  useCreatePipeline,
  useDeletePipeline,
  useGetPipelines,
  useUpdatePipeline,
} from '@/app/services/api/pipelines/clientRequests'
import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import messages from '@/messages/de.json'
import {
  FROST_SINK_URN,
  frostNode,
  GEO_TABLE_ID,
  geoPersistenceNode,
  passthroughPipeline,
  POSTGIS_SINK_URN,
  savablePipeline,
  savedAs,
} from '@/test-support/pipelineFixtures'
import { PERMISSION_NAMES, type PermissionName } from '@/types/currentUser'
import { type DataSink, DATASINK_STATUS, DATASINK_TYPES, type DataSinkType } from '@/types/datasinks'
import { latestUrnOf } from '@/utils/coreUrn'

import type { CorePipelineNode, PipelinePayload } from '../../_types/pipeline'
import { PipelineEditorWrapper } from './PipelineEditorWrapper'

const { routerPush } = vi.hoisted(() => ({ routerPush: vi.fn() }))

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
  useRouter: () => ({ push: routerPush, refresh: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/datasets/dataset-1/data-flow/pipeline-editor',
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({ useGetCurrentUser: vi.fn() }))
vi.mock('@/app/services/api/datasets/clientRequests', () => ({ useGetDataset: vi.fn() }))
vi.mock('@/app/services/api/datasources/clientRequests', () => ({ useGetDatasources: vi.fn() }))
vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: vi.fn(),
}))
vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  useGetPipelines: vi.fn(),
  useCreatePipeline: vi.fn(),
  useUpdatePipeline: vi.fn(),
  useDeletePipeline: vi.fn(),
}))
vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  useGetDataSinks: vi.fn(),
}))
vi.mock('@/app/services/api/datasets/layers/clientRequests', () => ({
  useGetLayers: () => ({ data: { data: [] }, isLoadingError: false }),
}))
vi.mock('@/app/services/api/mappings/clientRequests', () => ({
  useCreateMapping: vi.fn(),
  useUpdateMapping: vi.fn(),
  useDeleteMapping: vi.fn(),
}))

const mutation = (mutateAsync = vi.fn().mockResolvedValue({ data: {} })) =>
  ({ mutate: vi.fn(), mutateAsync, isPending: false }) as never

// A sink node references the Dataset's Data storage of its type; provide one active storage per type
// so the saved pipelines validate. The same storages feed the loaded-pipeline fixture, so the saved
// CORE model matches the reloaded one.
const storageOfType = (type: DataSinkType, id: string, configurationUrn: string): DataSink => ({
  id,
  dataSetId: 'dataset-1',
  name: type,
  pipelineIds: [],
  dataSinkType: type,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: { tables: [], entityTypes: [] },
  configurationUrn,
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

// The PostGIS storage has the table the fixture's Geo node writes into.
const postgisStorage: DataSink = {
  ...storageOfType(DATASINK_TYPES.POSTGIS, 'sink-guid-1', POSTGIS_SINK_URN),
  configuration: {
    tables: [
      {
        id: GEO_TABLE_ID,
        dataSetId: 'dataset-1',
        dataSinkId: 'sink-guid-1',
        name: 'my_table',
        element: 'urn:test:element:my_table',
        status: DATASINK_STATUS.PROVISIONED,
        inUseByLayer: false,
        createdAt: '2026-01-01T00:00:00',
        modifiedAt: '2026-01-01T00:00:00',
      },
    ],
    entityTypes: [],
  },
}

const STORAGES: DataSink[] = [storageOfType(DATASINK_TYPES.FROST, 'frost-guid-1', FROST_SINK_URN), postgisStorage]

let updatePipeline: Mock

const READ_PERMISSIONS: PermissionName[] = [
  PERMISSION_NAMES.DATASET_READ,
  PERMISSION_NAMES.DATASOURCE_READ,
  PERMISSION_NAMES.DATASTRUCTURE_READ,
]
const EDIT_PERMISSIONS: PermissionName[] = [
  ...READ_PERMISSIONS,
  PERMISSION_NAMES.DATASET_CREATE,
  PERMISSION_NAMES.DATASET_UPDATE,
]

const mockCurrentUserWith = (permissions: PermissionName[]) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'test-user-1',
      email: 'test.user1@test.com',
      title: 'MR' as const,
      firstName: 'Test',
      lastName: 'User',
      assignments: [{ scopeType: 'TENANT', scopeId: null, permissions }],
    },
  } as ReturnType<typeof useGetCurrentUser>)
}

beforeEach(() => {
  vi.clearAllMocks()
  updatePipeline = vi.fn().mockResolvedValue({ data: {} })

  mockCurrentUserWith(EDIT_PERMISSIONS)

  vi.mocked(useGetDataset).mockReturnValue({
    data: { data: { id: 'dataset-1', dataSetStatus: 'DRAFT', datapool: null, provisioned: false } },
    isPending: false,
    isLoading: false,
  } as unknown as ReturnType<typeof useGetDataset>)

  vi.mocked(useGetDatasources).mockReturnValue({
    data: { data: [] },
    isLoading: false,
    isError: false,
  } as unknown as ReturnType<typeof useGetDatasources>)

  vi.mocked(useGetDatastructureVersion).mockReturnValue({ data: undefined } as unknown as ReturnType<
    typeof useGetDatastructureVersion
  >)

  vi.mocked(useUpdatePipeline).mockReturnValue(mutation(updatePipeline))
  vi.mocked(useCreatePipeline).mockReturnValue(mutation())
  vi.mocked(useDeletePipeline).mockReturnValue(mutation())
  vi.mocked(useCreateMapping).mockReturnValue(mutation())
  vi.mocked(useUpdateMapping).mockReturnValue(mutation())
  vi.mocked(useDeleteMapping).mockReturnValue(mutation())
  vi.mocked(useGetDataSinks).mockReturnValue({ data: { data: STORAGES }, isLoading: false } as unknown as ReturnType<
    typeof useGetDataSinks
  >)
})

const sinks = [
  ['PostGIS', geoPersistenceNode()],
  ['FROST', frostNode()],
] as const

const editor = () => (
  <QueryClientProvider client={new QueryClient()}>
    <NextIntlClientProvider locale="de" messages={messages}>
      <PipelineEditorWrapper />
    </NextIntlClientProvider>
  </QueryClientProvider>
)

const loadPipeline = (sink: ReturnType<typeof frostNode>, build = savablePipeline) => {
  const response = savedAs(build(sink), STORAGES)
  vi.mocked(useGetPipelines).mockReturnValue({
    data: { data: [response] },
    isLoading: false,
  } as unknown as ReturnType<typeof useGetPipelines>)

  const { rerender } = render(editor())
  return { response, rerender }
}

const selectCronNode = async () => {
  const cronNode = await waitFor(() => {
    const node = document.querySelector('[data-id="cron-1"]')
    expect(node).not.toBeNull()
    return node!
  })
  fireEvent.click(cronNode)
  return screen.findByDisplayValue('0 0 * * * ?')
}

const editCronAndSave = async () => {
  const user = userEvent.setup()
  const cron = await selectCronNode()
  await user.clear(cron)
  await user.type(cron, '0 30 * * * ?')
  await user.click(screen.getByRole('button', { name: 'Alle speichern' }))
}

const savedPipeline = async () => {
  await waitFor(() => expect(updatePipeline).toHaveBeenCalledTimes(1))
  const { pipelineId, data } = updatePipeline.mock.calls[0][0] as { pipelineId: string; data: PipelinePayload }
  const nodeById = (id: string): CorePipelineNode | undefined => data.model.nodes.find(node => node.id === id)
  return { pipelineId, data, nodeById }
}

describe('saving from the Pipeline editor', () => {
  it.each(sinks)(
    'sends the CORE model of the reloaded %s pipeline unchanged except the edited cron expression',
    async (_label, sink) => {
      const model = loadPipeline(sink).response.model as PipelinePayload['model']

      await editCronAndSave()

      const { pipelineId, data } = await savedPipeline()
      expect(pipelineId).toBe('backend-pipeline-1')
      expect(data.model).toEqual({
        ...model,
        nodes: model.nodes.map(node => (node.id === 'cron-1' ? { ...node, cronExpression: '0 30 * * * ?' } : node)),
      })
    },
  )

  it.each(sinks)('saves a %s pipeline without a mapping', async (_label, sink) => {
    loadPipeline(sink, passthroughPipeline)

    await editCronAndSave()

    const { data } = await savedPipeline()
    expect(data.model.nodes.map(node => node.kind)).toEqual(['start', 'cron', 'source', 'sink', 'end'])
  })

  it.each(sinks)('references the Dataset storage of the %s sink node by its URN and id', async (label, sink) => {
    loadPipeline(sink)

    await editCronAndSave()

    const sinkType = label === 'FROST' ? DATASINK_TYPES.FROST : DATASINK_TYPES.POSTGIS
    const storage = STORAGES.find(s => s.dataSinkType === sinkType)!
    const { data, nodeById } = await savedPipeline()
    expect(nodeById(sink.id)).toMatchObject({ sinkRef: latestUrnOf(storage.configurationUrn!) })
    expect(data.dataSinkIds).toEqual([storage.id])
  })
})

describe('Pipeline editor after a failed request', () => {
  it('is read-only when the data sinks cannot be loaded', async () => {
    vi.mocked(useGetDataSinks).mockReturnValue({
      data: undefined,
      isLoading: false,
      isLoadingError: true,
    } as unknown as ReturnType<typeof useGetDataSinks>)

    loadPipeline(frostNode())

    await selectCronNode()

    expect(screen.queryByRole('button', { name: 'Alle speichern' })).not.toBeInTheDocument()
    expect(screen.queryByTitle('Neue Pipeline')).not.toBeInTheDocument()
    expect(screen.queryByTitle('Pipeline-Einstellungen')).not.toBeInTheDocument()
  })
})

describe('Pipeline editor in read-only mode', () => {
  it('exits to the Dataset detail page without the save/discard dialog', async () => {
    mockCurrentUserWith(READ_PERMISSIONS)
    const user = userEvent.setup()

    loadPipeline(frostNode())
    await selectCronNode()

    expect(screen.queryByRole('button', { name: 'Alle speichern' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Beenden' }))

    expect(routerPush).toHaveBeenCalledWith('/datasets/dataset-1')
    expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
  })

  it('exits without the save/discard dialog when the editor turns read-only with unsaved changes', async () => {
    const user = userEvent.setup()
    const { rerender } = loadPipeline(frostNode())
    const cron = await selectCronNode()
    await user.clear(cron)
    await user.type(cron, '0 30 * * * ?')
    expect(screen.getByText('(ungespeicherte Änderungen)')).toBeInTheDocument()

    mockCurrentUserWith(READ_PERMISSIONS)
    rerender(editor())
    expect(screen.queryByRole('button', { name: 'Alle speichern' })).not.toBeInTheDocument()
    expect(screen.getByText('(ungespeicherte Änderungen)')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Beenden' }))

    expect(routerPush).toHaveBeenCalledWith('/datasets/dataset-1')
    expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
  })
})
