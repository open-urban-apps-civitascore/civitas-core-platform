import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, type Mock, vi } from 'vitest'

import { useGetDataset } from '@/app/services/api/datasets/clientRequests'
import {
  useCreateDataSink,
  useDeleteDataSink,
  useGetDataSinks,
  useUpdateDataSink,
} from '@/app/services/api/datasets/datasinks/clientRequests'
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
  frostNode,
  geoPersistenceNode,
  passthroughPipeline,
  savablePipeline,
  savedAs,
  TARGET_STRUCTURE_URN,
} from '@/test-support/pipelineFixtures'
import { PERMISSION_NAMES, type PermissionName } from '@/types/currentUser'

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
  useCreateDataSink: vi.fn(),
  useUpdateDataSink: vi.fn(),
  useDeleteDataSink: vi.fn(),
  useGetDataSinks: vi.fn(),
}))
vi.mock('@/app/services/api/datasets/layers/clientRequests', () => ({
  useGetLayers: () => ({ data: { data: [] }, isLoadingError: false }),
}))
vi.mock('@/hooks/use-data-sink-removal-state', () => ({
  useDataSinkRemovalState: () => ({ removalState: { dataSinks: [], layers: [], apis: [] }, isLoadingError: false }),
}))
vi.mock('@/app/services/api/mappings/clientRequests', () => ({
  useCreateMapping: vi.fn(),
  useUpdateMapping: vi.fn(),
  useDeleteMapping: vi.fn(),
}))

const CREATED_SINK_URN = 'urn:core:platform:civitas:datasink:common:67bd068f-4fda-81dc-ba34-7fc85bf1b7f6:1.0.0'

const mutation = (mutateAsync = vi.fn().mockResolvedValue({ data: {} })) =>
  ({ mutate: vi.fn(), mutateAsync, isPending: false }) as never

let updatePipeline: Mock
let createDataSink: Mock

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
  createDataSink = vi.fn().mockResolvedValue({ data: { id: 'created-sink-guid', configurationUrn: CREATED_SINK_URN } })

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
  vi.mocked(useCreateDataSink).mockReturnValue(mutation(createDataSink))
  vi.mocked(useUpdateDataSink).mockReturnValue(mutation())
  vi.mocked(useDeleteDataSink).mockReturnValue(mutation())
  vi.mocked(useCreateMapping).mockReturnValue(mutation())
  vi.mocked(useUpdateMapping).mockReturnValue(mutation())
  vi.mocked(useDeleteMapping).mockReturnValue(mutation())
  vi.mocked(useGetDataSinks).mockReturnValue({ data: { data: [] }, isLoading: false } as unknown as ReturnType<
    typeof useGetDataSinks
  >)
})

const sinks = [
  ['PostGIS', geoPersistenceNode()],
  ['FROST', frostNode()],
] as const

const editor = () => (
  <NextIntlClientProvider locale="de" messages={messages}>
    <PipelineEditorWrapper />
  </NextIntlClientProvider>
)

const loadPipeline = (sink: ReturnType<typeof frostNode>, build = savablePipeline) => {
  const response = savedAs(build(sink))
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

  const newSinks = [
    [
      'FROST',
      frostNode({ data: { entityId: undefined, configurationUrn: undefined } }),
      { dataSinkType: 'FROST', configuration: { port: 'Things', element: TARGET_STRUCTURE_URN } },
    ],
    [
      'PostGIS',
      geoPersistenceNode({ data: { entityId: undefined, configurationUrn: undefined } }),
      { dataSinkType: 'POSTGIS', configuration: { tableName: 'my_table', element: TARGET_STRUCTURE_URN } },
    ],
  ] as const

  it.each(newSinks)('creates the new %s sink and references it by the returned URN', async (_label, sink, payload) => {
    loadPipeline(sink)

    await editCronAndSave()

    const { data, nodeById } = await savedPipeline()
    expect(createDataSink).toHaveBeenCalledTimes(1)
    expect(createDataSink).toHaveBeenCalledWith({ datasetId: 'dataset-1', data: payload })
    expect(nodeById(sink.id)).toMatchObject({ sinkRef: CREATED_SINK_URN })
    expect(data.dataSinkIds).toEqual(['created-sink-guid'])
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
