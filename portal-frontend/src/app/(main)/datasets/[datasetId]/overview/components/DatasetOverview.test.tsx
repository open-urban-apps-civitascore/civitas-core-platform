import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { PERMISSION_NAMES, PermissionName } from '@/types/currentUser'
import { Dataset } from '@/types/datasets'

import { DatasetOverview } from './DatasetOverview'

const mockPatchDataset = vi.fn().mockResolvedValue(undefined)
const mockMoveDataset = vi.fn()
const mockPush = vi.fn()
const mockRefresh = vi.fn()
const mockStageDataset = vi.fn().mockResolvedValue(undefined)
const mockUnstageDataset = vi.fn().mockResolvedValue(undefined)
const mockReleaseDataset = vi.fn().mockResolvedValue(undefined)
const mockUnreleaseDataset = vi.fn().mockResolvedValue(undefined)
const mockUpdateReadyDatasetMeta = vi.fn().mockResolvedValue(undefined)
const mockUpdateReleasedDatasetMeta = vi.fn().mockResolvedValue(undefined)

vi.mock('@/app/services/api/datasets/clientRequests', () => ({
  usePatchDataset: () => ({ mutateAsync: mockPatchDataset, isPending: false }),
  useMoveDataset: () => ({ mutateAsync: mockMoveDataset, isPending: false }),
  useStageDataset: () => ({ mutateAsync: mockStageDataset, isPending: false }),
  useUnstageDataset: () => ({ mutateAsync: mockUnstageDataset, isPending: false }),
  useReleaseDataset: () => ({ mutateAsync: mockReleaseDataset, isPending: false }),
  useUnreleaseDataset: () => ({ mutateAsync: mockUnreleaseDataset, isPending: false }),
  useUpdateReadyDatasetMeta: () => ({ mutateAsync: mockUpdateReadyDatasetMeta, isPending: false }),
  useUpdateReleasedDatasetMeta: () => ({ mutateAsync: mockUpdateReleasedDatasetMeta, isPending: false }),
  useGetDataset: () => ({ data: undefined }),
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const mockRefetchVisualizations = vi.fn()
let mockVisualizationsQuery: { data: undefined; isError: boolean; refetch: () => void } = {
  data: undefined,
  isError: false,
  refetch: mockRefetchVisualizations,
}

vi.mock('@/app/services/api/visualizations/clientRequests', () => ({
  useGetVisualizations: () => mockVisualizationsQuery,
}))

const mockCurrentUser = (permissions: PermissionName[]) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'current',
      email: 'current@test.com',
      title: 'MR' as const,
      firstName: 'Current',
      lastName: 'User',
      assignments: [
        {
          scopeType: 'DATASET',
          scopeId: 'test-id',
          permissions,
        },
      ],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

// Only TENANT scope grants DATASOURCE_READ and DATASTRUCTURE_READ; DATASET scope filters them out.
const mockTenantPermissions = (permissions: PermissionName[]) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'current',
      email: 'current@test.com',
      title: 'MR' as const,
      firstName: 'Current',
      lastName: 'User',
      assignments: [{ scopeType: 'TENANT', scopeId: null, permissions }],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

const mockCurrentUserWithDatapoolScope = (permissions: PermissionName[], datapoolId: string) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'current',
      email: 'current@test.com',
      title: 'MR' as const,
      firstName: 'Current',
      lastName: 'User',
      assignments: [{ scopeType: 'DATAPOOL', scopeId: datapoolId, permissions }],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

let mockSearchParams = new URLSearchParams()

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush, refresh: mockRefresh }),
  useSearchParams: () => mockSearchParams,
  usePathname: () => '/datasets/ds-1',
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
  useLocale: () => 'de',
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() },
}))

vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  useGetPipelines: () => ({ data: { data: [] } }),
  useDeletePipeline: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('@/app/services/api/datasources/clientRequests', () => ({
  useGetDatasources: () => ({ data: { data: [] } }),
}))

const POSTGIS_STORAGE = {
  id: 'sink-1',
  dataSinkType: 'POSTGIS',
  status: 'CONFIGURED',
  name: 'Storage 1',
  pipelineIds: [],
  inUseByPipeline: false,
  configuration: { tables: [], entityTypes: [] },
}
let mockDataSinks: unknown[] = [POSTGIS_STORAGE]
let mockIsDataSinkListLoaded = true
let mockHasDataSinkRefetchFailed = false
vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useDeleteDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useGetDataSinks: () => ({
    data: mockIsDataSinkListLoaded ? { data: mockDataSinks } : undefined,
    isSuccess: mockIsDataSinkListLoaded && !mockHasDataSinkRefetchFailed,
    isError: mockHasDataSinkRefetchFailed,
  }),
}))

vi.mock('@/contexts/unsaved-changes/UnsavedChangesContext', () => ({
  useUnsavedChanges: () => ({
    setHasUnsavedChanges: vi.fn(),
    setSaveHandler: vi.fn(),
    hasUnsavedChanges: false,
    requestNavigation: vi.fn(),
  }),
}))

const makeDraftDataset = (overrides: Partial<Dataset> = {}): Dataset => ({
  id: 'test-id',
  name: 'Test Dataset',
  description: 'A test dataset',
  dataSetStatus: 'DRAFT',
  pipelines: [],
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  openDataAccess: false,
  createdBy: { id: 'user-1', name: 'User One' },
  datapool: null,
  ...overrides,
})

const defaultDataset = makeDraftDataset()

const defaultProps = {
  dataset: defaultDataset,
  groupCount: 1,
  roleCount: 1,
  datapoolOptions: [
    { value: 'datapool-1', label: 'Datapool 1' },
    { value: 'datapool-2', label: 'Datapool 2' },
  ],
}

const renderComponent = (props: Partial<typeof defaultProps> = {}) =>
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <DatasetOverview {...defaultProps} {...props} />
    </QueryClientProvider>,
  )

describe('DatasetOverview', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockSearchParams = new URLSearchParams()
    mockVisualizationsQuery = { data: undefined, isError: false, refetch: mockRefetchVisualizations }
    mockCurrentUser([PERMISSION_NAMES.DATASET_UPDATE, PERMISSION_NAMES.DATASET_RELEASE])
    mockDataSinks = [POSTGIS_STORAGE]
    mockIsDataSinkListLoaded = true
    mockHasDataSinkRefetchFailed = false
  })

  const getStatusOption = (status: string) => screen.getByTestId(`statusOption-${status.toLowerCase()}`)
  const clickEditButton = () => fireEvent.click(screen.getByTestId('editButton'))
  const openStatusDropdown = () => userEvent.click(screen.getByTestId('statusDropdown'))

  describe('Permission gating', () => {
    it('shows Edit button when user has DATASET_UPDATE permission', () => {
      mockCurrentUser([PERMISSION_NAMES.DATASET_UPDATE])
      renderComponent()
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
    })

    it('hides Edit button when user lacks DATASET_UPDATE permission', () => {
      mockCurrentUser([])
      renderComponent()
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })

    it('shows Edit button when user has DATASET_UPDATE via DATAPOOL assignment for the dataset pool', () => {
      mockCurrentUserWithDatapoolScope([PERMISSION_NAMES.DATASET_UPDATE], 'pool-1')
      renderComponent({ dataset: makeDraftDataset({ id: 'test-id', datapool: { id: 'pool-1', name: 'Pool 1' } }) })
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
    })

    it('hides Edit button when DATAPOOL assignment is for a different pool', () => {
      mockCurrentUserWithDatapoolScope([PERMISSION_NAMES.DATASET_UPDATE], 'pool-2')
      renderComponent({ dataset: makeDraftDataset({ id: 'test-id', datapool: { id: 'pool-1', name: 'Pool 1' } }) })
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })

    it('hides Edit button when dataset has no datapool and user only has DATAPOOL assignment', () => {
      mockCurrentUserWithDatapoolScope([PERMISSION_NAMES.DATASET_UPDATE], 'pool-1')
      renderComponent({ dataset: makeDraftDataset({ id: 'test-id', datapool: null }) })
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })

    it('hides Edit button on an AVAILABLE dataset when user lacks DATASET_RELEASE permission', () => {
      mockCurrentUser([PERMISSION_NAMES.DATASET_UPDATE])
      renderComponent({ dataset: makeDraftDataset({ dataSetStatus: 'AVAILABLE' }) })
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })

    it('shows Edit button on a READY dataset when user has only DATASET_UPDATE permission', () => {
      mockCurrentUser([PERMISSION_NAMES.DATASET_UPDATE])
      renderComponent({ dataset: makeDraftDataset({ dataSetStatus: 'READY' }) })
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
    })

    it('always shows access management completion card', () => {
      mockCurrentUser([])
      renderComponent()
      expect(screen.getByText('overview.completion.accessManagement.title')).toBeInTheDocument()
    })
  })

  describe('Edit mode UI', () => {
    it('starts in edit mode when mode=edit param is present', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      renderComponent()

      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('nameTextField')).not.toBeDisabled()
    })

    it('stays in read-only mode when mode=edit param is present but the user lacks DATASET_UPDATE', () => {
      mockCurrentUser([])
      mockSearchParams = new URLSearchParams('mode=edit')
      renderComponent()

      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('nameTextField')).toBeDisabled()
    })

    it('enters edit mode when Edit button is clicked', async () => {
      renderComponent()
      clickEditButton()

      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
    })

    it('switches to read-only when the user loses DATASET_UPDATE while editing', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
      const { rerender } = render(
        <QueryClientProvider client={queryClient}>
          <DatasetOverview {...defaultProps} />
        </QueryClientProvider>,
      )
      expect(screen.getByTestId('nameTextField')).not.toBeDisabled()

      mockCurrentUser([])
      rerender(
        <QueryClientProvider client={queryClient}>
          <DatasetOverview {...defaultProps} />
        </QueryClientProvider>,
      )

      expect(screen.getByTestId('nameTextField')).toBeDisabled()
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })

    it('form is editable after clicking Edit', async () => {
      renderComponent()
      expect(screen.getByTestId('nameTextField')).toBeDisabled()
      expect(screen.getByTestId('descriptionTextArea')).toBeDisabled()
      clickEditButton()
      expect(screen.getByTestId('nameTextField')).not.toBeDisabled()
      expect(screen.getByTestId('descriptionTextArea')).not.toBeDisabled()
    })
  })

  describe('Status availability and auto-revert', () => {
    describe('READY and AVAILABLE are disabled when canStage is false', () => {
      it('when neither a pipeline, a storage nor a named API is present', async () => {
        mockDataSinks = []
        renderComponent({
          dataset: makeDraftDataset({ pipelines: [] }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).toHaveAttribute('aria-disabled', 'true')
      })

      it('when form name is too short', async () => {
        renderComponent({
          dataset: makeDraftDataset({
            name: 'AB',
            pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
          }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).toHaveAttribute('aria-disabled', 'true')
      })

      it('when description is empty', async () => {
        renderComponent({
          dataset: makeDraftDataset({
            description: '',
            pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
          }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).toHaveAttribute('aria-disabled', 'true')
      })
    })

    describe('READY and AVAILABLE are enabled when canStage is true', () => {
      it('when pipelines present and form passes strict schema', async () => {
        renderComponent({
          dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).not.toHaveAttribute('aria-disabled', 'true')
      })

      it('when only an active storage is present', async () => {
        mockDataSinks = [
          {
            id: 'sink-1',
            dataSinkType: 'POSTGIS',
            status: 'PROVISIONED',
            name: 'Storage 1',
            pipelineIds: [],
            inUseByPipeline: false,
            configuration: { tables: [], entityTypes: [] },
          },
        ]
        renderComponent({
          dataset: makeDraftDataset({ pipelines: [] }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).not.toHaveAttribute('aria-disabled', 'true')
      })

      it('when only a storage scheduled for deletion is present (releasing runs the deletion)', async () => {
        mockDataSinks = [
          {
            id: 'sink-1',
            dataSinkType: 'POSTGIS',
            status: 'SCHEDULED_FOR_DELETION',
            name: 'Storage 1',
            pipelineIds: [],
            inUseByPipeline: false,
            configuration: { tables: [], entityTypes: [] },
          },
        ]
        renderComponent({
          dataset: makeDraftDataset({ pipelines: [] }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
      })

      it('when only a named API is present', async () => {
        mockDataSinks = []
        renderComponent({
          dataset: makeDraftDataset({
            pipelines: [],
            namedApis: [{ id: 'a1', name: 'NGSI-LD', slug: 'ngsi-ld', standard: 'NGSI_LD' }],
          }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
      })

      it('when distribution present and form valid but no assignments (assignments not required)', async () => {
        renderComponent({
          dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
          groupCount: 0,
          roleCount: 0,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).not.toHaveAttribute('aria-disabled', 'true')
      })

      it('becomes enabled when description is filled in edit mode', async () => {
        renderComponent({
          dataset: makeDraftDataset({
            description: '',
            pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
          }),
          groupCount: 1,
          roleCount: 1,
        })
        clickEditButton()
        await openStatusDropdown()
        expect(getStatusOption('READY')).toHaveAttribute('aria-disabled', 'true')

        await userEvent.keyboard('{Escape}')
        await act(async () => {
          fireEvent.change(screen.getByTestId('descriptionTextArea'), { target: { value: 'Now it has a description' } })
        })

        await openStatusDropdown()
        expect(getStatusOption('READY')).not.toHaveAttribute('aria-disabled', 'true')
        expect(getStatusOption('AVAILABLE')).not.toHaveAttribute('aria-disabled', 'true')
      })
    })

    describe('auto-reverts status to DRAFT and shows toast when canStage becomes false', () => {
      it.each([{ dataSetStatus: 'READY' as const }, { dataSetStatus: 'AVAILABLE' as const }])(
        'keeps $dataSetStatus when assignments drop to 0 (assignments not required)',
        async ({ dataSetStatus }) => {
          const { rerender } = renderComponent({
            dataset: makeDraftDataset({
              dataSetStatus,
              pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
            }),
            groupCount: 1,
            roleCount: 1,
          })

          expect(screen.getByTestId('statusBadge')).toHaveTextContent(dataSetStatus)

          await act(async () => {
            rerender(
              <QueryClientProvider client={new QueryClient()}>
                <DatasetOverview
                  dataset={makeDraftDataset({
                    dataSetStatus,
                    pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
                  })}
                  groupCount={0}
                  roleCount={0}
                  datapoolOptions={defaultProps.datapoolOptions}
                />
              </QueryClientProvider>,
            )
          })

          expect(screen.getByTestId('statusBadge')).toHaveTextContent(dataSetStatus)
          expect(toast.info).not.toHaveBeenCalled()
        },
      )

      describe('with a Data storage as the only distribution', () => {
        const storageOnlyProps = {
          ...defaultProps,
          dataset: makeDraftDataset({ dataSetStatus: 'READY', pipelines: [], namedApis: [] }),
        }
        const renderStorageOnly = () => {
          mockIsDataSinkListLoaded = false
          const view = renderComponent(storageOnlyProps)
          const finishLoading = () =>
            act(async () => {
              mockIsDataSinkListLoaded = true
              view.rerender(
                <QueryClientProvider client={new QueryClient()}>
                  <DatasetOverview {...storageOnlyProps} />
                </QueryClientProvider>,
              )
            })
          return finishLoading
        }

        it('keeps READY while the Data storages load', async () => {
          const finishLoading = renderStorageOnly()
          expect(screen.getByTestId('statusBadge')).toHaveTextContent('READY')

          await finishLoading()
          expect(screen.getByTestId('statusBadge')).toHaveTextContent('READY')
          expect(toast.info).not.toHaveBeenCalled()
        })

        it('reverts to DRAFT once the loaded list has no Data storage', async () => {
          mockDataSinks = []
          const finishLoading = renderStorageOnly()
          expect(screen.getByTestId('statusBadge')).toHaveTextContent('READY')

          await finishLoading()
          expect(screen.getByTestId('statusBadge')).toHaveTextContent('DRAFT')
          expect(toast.info).toHaveBeenCalledWith('info.switchMode')
        })
      })

      it('reverts from READY to DRAFT and shows toast when description is removed', async () => {
        const { rerender } = renderComponent({
          dataset: makeDraftDataset({
            dataSetStatus: 'READY',
            description: 'A meaningful description',
            pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
          }),
          groupCount: 1,
          roleCount: 1,
        })

        expect(screen.getByTestId('statusBadge')).toHaveTextContent('READY')

        rerender(
          <QueryClientProvider client={new QueryClient()}>
            <DatasetOverview
              dataset={makeDraftDataset({
                dataSetStatus: 'READY',
                description: '',
                pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
              })}
              groupCount={1}
              roleCount={1}
              datapoolOptions={defaultProps.datapoolOptions}
            />
          </QueryClientProvider>,
        )

        expect(screen.getByTestId('statusBadge')).toHaveTextContent('DRAFT')
        expect(toast.info).toHaveBeenCalledWith('info.switchMode')
      })
    })
  })

  describe('Save uses pickDirtyValues: only changed fields are sent', () => {
    it('calls mockPatchDataset with only changed fields (name) when only name is modified', async () => {
      renderComponent()
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })

      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(expect.objectContaining({ name: 'Updated Name' }))
      })
    })

    it('calls mockPatchDataset with only changed fields (description) when only description is modified', async () => {
      renderComponent()
      clickEditButton()

      fireEvent.change(screen.getByTestId('descriptionTextArea'), { target: { value: 'New description text' } })
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(expect.objectContaining({ description: 'New description text' }))
      })
    })

    it('calls stageDataset when status changes from DRAFT to READY', async () => {
      renderComponent({
        dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockStageDataset).toHaveBeenCalledWith('test-id')
      })
    })

    it('calls unstageDataset when status changes from READY to DRAFT', async () => {
      renderComponent({
        dataset: makeDraftDataset({
          dataSetStatus: 'READY',
          pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
        }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('DRAFT'))
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockUnstageDataset).toHaveBeenCalledWith('test-id')
      })
    })

    it('calls unreleaseDataset when status changes from AVAILABLE to READY', async () => {
      renderComponent({
        dataset: makeDraftDataset({
          dataSetStatus: 'AVAILABLE',
          pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
        }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockUnreleaseDataset).toHaveBeenCalledWith('test-id')
      })
    })

    it('calls unreleaseDataset and unstageDataset when status changes from AVAILABLE to DRAFT', async () => {
      renderComponent({
        dataset: makeDraftDataset({
          dataSetStatus: 'AVAILABLE',
          pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
        }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('DRAFT'))
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockUnreleaseDataset).toHaveBeenCalledWith('test-id')
        expect(mockUnstageDataset).toHaveBeenCalledWith('test-id')
      })
    })

    it('calls updateReadyDatasetMeta when saving form changes on a READY dataset', async () => {
      renderComponent({
        dataset: makeDraftDataset({
          dataSetStatus: 'READY',
          pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
        }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })

      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockUpdateReadyDatasetMeta).toHaveBeenCalledWith(
          expect.objectContaining({ name: 'Updated Name', id: 'test-id' }),
        )
      })
      expect(mockUpdateReleasedDatasetMeta).not.toHaveBeenCalled()
      expect(mockPatchDataset).not.toHaveBeenCalled()
    })

    it('calls updateReleasedDatasetMeta when saving form changes on an AVAILABLE dataset', async () => {
      renderComponent({
        dataset: makeDraftDataset({
          dataSetStatus: 'AVAILABLE',
          pipelines: [{ id: 'p1', name: 'Pipeline 1' }],
        }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })

      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(mockUpdateReleasedDatasetMeta).toHaveBeenCalledWith(
          expect.objectContaining({ name: 'Updated Name', id: 'test-id' }),
        )
      })
    })
  })

  describe('Save error handling: scope-violation vs. saga vs. generic', () => {
    it('shows the scope-violation toast when the save fails with a DATASOURCE_SCOPE_VIOLATION 422', async () => {
      mockPatchDataset.mockRejectedValueOnce(
        mockApiError(422, 'scope violation', 'urn:civitas:error:DATASOURCE_SCOPE_VIOLATION'),
      )
      renderComponent()
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.datasourceScopeViolation')
      })
      expect(toast.error).not.toHaveBeenCalledWith('messages.transitionError')
    })

    it('shows the saga toast when the save is rejected because a saga is running', async () => {
      mockPatchDataset.mockRejectedValueOnce(
        mockApiError(409, 'Cannot release while a saga is in-flight: CREATE', 'urn:civitas:error:SAGA_IN_FLIGHT'),
      )
      renderComponent()
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.sagaInFlightError')
      })
      expect(toast.error).not.toHaveBeenCalledWith('messages.transitionError')
    })

    it('shows the generic transition-error toast for any other save failure', async () => {
      mockPatchDataset.mockRejectedValueOnce(new Error('boom'))
      renderComponent()
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.transitionError')
      })
      expect(toast.error).not.toHaveBeenCalledWith('messages.datasourceScopeViolation')
    })
  })

  describe('Moving the dataset to another Data pool', () => {
    const MOVE_PERMISSIONS: PermissionName[] = [
      PERMISSION_NAMES.DATASET_READ,
      PERMISSION_NAMES.DATASET_UPDATE,
      PERMISSION_NAMES.DATASET_RELEASE,
      PERMISSION_NAMES.DATASET_CREATE,
      PERMISSION_NAMES.DATAPOOL_READ,
      PERMISSION_NAMES.DATAPOOL_UPDATE,
    ]
    const datasetInPool1 = makeDraftDataset({ datapool: { id: 'datapool-1', name: 'Datapool 1' } })

    const movedTo = (poolId: string | null) => ({
      data: { id: 'test-id', datapool: poolId ? { id: poolId, name: poolId } : null },
    })

    const confirmPoolChange = () => fireEvent.click(screen.getByText('confirmButton'))

    const selectDatapool = (label: string) => {
      fireEvent.click(screen.getByRole('combobox'))
      fireEvent.click(within(screen.getByTestId('datapoolIdSelectContent')).getByText(label))
      confirmPoolChange()
    }

    const selectNoDatapool = () => {
      fireEvent.click(screen.getByRole('combobox'))
      fireEvent.click(screen.getByTestId('datapoolIdSelectItemPlaceholder'))
      confirmPoolChange()
    }

    const submitForm = () => fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))

    const startEditing = (dataset: Dataset = datasetInPool1) => {
      renderComponent({ dataset })
      clickEditButton()
    }

    beforeEach(() => {
      mockTenantPermissions(MOVE_PERMISSIONS)
      mockMoveDataset.mockResolvedValue(movedTo('datapool-2'))
    })

    it('calls the move once with the selected pool', async () => {
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(mockMoveDataset).toHaveBeenCalledTimes(1)
      })
      expect(mockMoveDataset).toHaveBeenCalledWith({ id: 'test-id', datapoolId: 'datapool-2' })
    })

    it('calls the move with null for "no pool"', async () => {
      mockMoveDataset.mockResolvedValue(movedTo(null))
      startEditing()
      selectNoDatapool()
      submitForm()

      await waitFor(() => {
        expect(mockMoveDataset).toHaveBeenCalledWith({ id: 'test-id', datapoolId: null })
      })
    })

    it('does not save fields and shows only the move toast when only the pool changed', async () => {
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(toast.success).toHaveBeenCalledWith('messages.moveSuccess')
      })
      expect(mockPatchDataset).not.toHaveBeenCalled()
      expect(toast.success).not.toHaveBeenCalledWith('messages.updateSuccess')
    })

    it('does not call the move when the pool did not change', async () => {
      startEditing()
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      submitForm()

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalled()
      })
      expect(mockMoveDataset).not.toHaveBeenCalled()
    })

    it('moves first, then saves the fields, then runs the status steps', async () => {
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(mockStageDataset).toHaveBeenCalledWith('test-id')
      })
      const moveOrder = mockMoveDataset.mock.invocationCallOrder[0]
      const saveOrder = mockPatchDataset.mock.invocationCallOrder[0]
      const stageOrder = mockStageDataset.mock.invocationCallOrder[0]
      expect(moveOrder).toBeLessThan(saveOrder)
      expect(saveOrder).toBeLessThan(stageOrder)
    })

    it.each([
      ['a missing permission', mockApiError(403, 'forbidden'), 'messages.changesNotSavedAfterMoveForbidden'],
      ['any other error', new Error('boom'), 'messages.changesNotSavedAfterMove'],
    ])('says the changes were not saved when the save fails after the move with %s', async (_name, error, message) => {
      mockPatchDataset.mockRejectedValueOnce(error)
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith(message)
      })
      expect(toast.error).toHaveBeenCalledTimes(1)
      expect(mockMoveDataset).toHaveBeenCalledTimes(1)
      expect(mockStageDataset).not.toHaveBeenCalled()
      expect(mockRefresh).toHaveBeenCalled()
    })

    it.each([
      ['DRAFT', () => mockPatchDataset, 'Datapool 2'],
      ['DRAFT', () => mockPatchDataset, null],
      ['READY', () => mockUpdateReadyDatasetMeta, 'Datapool 2'],
      ['READY', () => mockUpdateReadyDatasetMeta, null],
      ['AVAILABLE', () => mockUpdateReleasedDatasetMeta, 'Datapool 2'],
      ['AVAILABLE', () => mockUpdateReleasedDatasetMeta, null],
    ] as const)(
      'does not send the Data pool with the field save of a %s dataset moved to %s',
      async (dataSetStatus, getSave, target) => {
        mockMoveDataset.mockResolvedValue(movedTo(target ? 'datapool-2' : null))
        startEditing({ ...datasetInPool1, dataSetStatus, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
        await act(async () => {
          fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
        })
        if (target) {
          selectDatapool(target)
        } else {
          selectNoDatapool()
        }
        submitForm()

        await waitFor(() => {
          expect(getSave()).toHaveBeenCalledWith(expect.objectContaining({ name: 'Updated Name' }))
        })
        // The request body as it is sent: JSON drops keys whose value is undefined
        const sentBody = JSON.parse(JSON.stringify(getSave().mock.calls[0][0]))
        expect(sentBody).not.toHaveProperty('datapoolId')
        expect(mockMoveDataset).toHaveBeenCalledWith({ id: 'test-id', datapoolId: target ? 'datapool-2' : null })
      },
    )

    it('skips the status steps and keeps the old pool when the move fails', async () => {
      mockMoveDataset.mockRejectedValueOnce(new Error('boom'))
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.moveError')
      })
      expect(mockStageDataset).not.toHaveBeenCalled()
      expect(screen.getByRole('combobox')).toHaveTextContent('Datapool 1')
      expect(mockRefresh).toHaveBeenCalled()
    })

    it.each([
      ['a missing permission', mockApiError(403, 'forbidden'), 'messages.moveForbidden'],
      ['a missing target pool', mockApiError(404, 'not found'), 'messages.moveTargetNotFound'],
      [
        'a pool changed in the meantime',
        mockApiError(409, 'changed', 'urn:civitas:error:DATASET_POOL_CHANGED'),
        'messages.poolChangedError',
      ],
      [
        'a Data source scope violation',
        mockApiError(422, 'scope', 'urn:civitas:error:DATASOURCE_SCOPE_VIOLATION'),
        'messages.datasourceScopeViolation',
      ],
      ['any other error', new Error('boom'), 'messages.moveError'],
    ])('shows the message for %s and keeps the old pool', async (_name, error, message) => {
      mockMoveDataset.mockRejectedValueOnce(error)
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith(message)
      })
      expect(screen.getByRole('combobox')).toHaveTextContent('Datapool 1')
      expect(mockRefresh).toHaveBeenCalled()
    })

    it('keeps the changed fields and the old pool and saves nothing when a running saga refuses the move', async () => {
      mockMoveDataset.mockRejectedValueOnce(mockApiError(409, 'saga', 'urn:civitas:error:SAGA_IN_FLIGHT'))
      startEditing()
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.sagaInFlightError')
      })
      expect(toast.error).toHaveBeenCalledTimes(1)
      expect(mockPatchDataset).not.toHaveBeenCalled()
      expect(mockRefresh).not.toHaveBeenCalled()
      expect(screen.getByRole('combobox')).toHaveTextContent('Datapool 1')
      expect(screen.getByTestId('nameTextField')).toHaveValue('Updated Name')
    })

    it('reloads when a status step fails after the move', async () => {
      mockStageDataset.mockRejectedValueOnce(new Error('boom'))
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.transitionError')
      })
      expect(mockMoveDataset).toHaveBeenCalledTimes(1)
      expect(mockRefresh).toHaveBeenCalled()
    })

    it('reloads the dataset after a move when the user may still read it', async () => {
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(mockRefresh).toHaveBeenCalled()
      })
      expect(mockPush).not.toHaveBeenCalled()
    })

    const mockReadOnlyInPool = (poolId: string) => {
      const withoutRead = MOVE_PERMISSIONS.filter(permission => permission !== PERMISSION_NAMES.DATASET_READ)
      vi.mocked(useGetCurrentUser).mockReturnValue({
        data: {
          username: 'current',
          email: 'current@test.com',
          title: 'MR' as const,
          firstName: 'Current',
          lastName: 'User',
          assignments: [
            { scopeType: 'TENANT', scopeId: null, permissions: withoutRead },
            { scopeType: 'DATAPOOL', scopeId: poolId, permissions: [PERMISSION_NAMES.DATASET_READ] },
          ],
        },
      } as unknown as ReturnType<typeof useGetCurrentUser>)
    }

    it('reloads when the user may read the dataset only in the pool it was moved to', async () => {
      mockReadOnlyInPool('datapool-2')
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(mockRefresh).toHaveBeenCalled()
      })
      expect(mockPush).not.toHaveBeenCalled()
    })

    it('opens the dataset list when the user may read the dataset only in the old pool', async () => {
      mockReadOnlyInPool('datapool-1')
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(mockPush).toHaveBeenCalledWith('/datasets')
      })
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('shows the update toast for the saved fields when the move then fails', async () => {
      mockMoveDataset.mockRejectedValueOnce(mockApiError(403, 'forbidden'))
      startEditing()
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.moveForbidden')
      })
      expect(toast.success).toHaveBeenCalledWith('messages.updateSuccess')
      expect(mockPatchDataset).toHaveBeenCalledWith(expect.objectContaining({ name: 'Updated Name' }))
    })

    it('reloads once when a status step fails with an invalid pipeline closure after the move', async () => {
      mockStageDataset.mockRejectedValueOnce(mockApiError(422, 'closure', 'urn:civitas:error:PIPELINE_CLOSURE_INVALID'))
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(mockStageDataset).toHaveBeenCalled()
      })
      await waitFor(() => {
        expect(mockRefresh).toHaveBeenCalledTimes(1)
      })
    })

    it('opens the dataset list when a status step fails after a move without read access', async () => {
      mockTenantPermissions(MOVE_PERMISSIONS.filter(permission => permission !== PERMISSION_NAMES.DATASET_READ))
      mockStageDataset.mockRejectedValueOnce(new Error('boom'))
      startEditing({ ...datasetInPool1, pipelines: [{ id: 'p1', name: 'Pipeline 1' }] })
      selectDatapool('Datapool 2')
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      submitForm()

      await waitFor(() => {
        expect(mockPush).toHaveBeenCalledWith('/datasets')
      })
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('opens the dataset list after a move when the user may no longer read the dataset', async () => {
      mockTenantPermissions(MOVE_PERMISSIONS.filter(permission => permission !== PERMISSION_NAMES.DATASET_READ))
      startEditing()
      selectDatapool('Datapool 2')
      submitForm()

      await waitFor(() => {
        expect(mockPush).toHaveBeenCalledWith('/datasets')
      })
      expect(mockRefresh).not.toHaveBeenCalled()
    })
  })

  describe('Exit and discard: form and status reset', () => {
    it('shows ExitWarningModal when Cancel is clicked with unsaved changes', async () => {
      renderComponent()
      clickEditButton()

      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Changed Name' } })
      })

      fireEvent.click(screen.getByTestId('cancelButton'))

      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()
    })

    it('exits to read-only mode without modal when no unsaved changes', async () => {
      renderComponent()
      clickEditButton()

      fireEvent.click(screen.getByTestId('cancelButton'))

      expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
    })

    it('discarding resets form values and status to original dataset values and clears exit modal', async () => {
      renderComponent({
        dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))

      expect(screen.getByTestId('statusDropdown')).toHaveTextContent('READY')

      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('discardButton'))

      expect(screen.getByTestId('statusBadge')).toHaveTextContent('DRAFT')
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
      expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
    })

    it('save-and-exit from modal calls mockStageDataset and closes modal on success', async () => {
      renderComponent({
        dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
      })

      clickEditButton()
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))
      fireEvent.click(screen.getByTestId('cancelButton'))

      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()

      fireEvent.click(screen.getByTestId('saveButton'))

      expect(mockStageDataset).toHaveBeenCalledWith('test-id')
      await waitFor(() => {
        expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
      })
    })
  })

  describe('Completion steps', () => {
    it('renders data flow completion card', () => {
      renderComponent()
      expect(screen.getByText('overview.completion.dataFlow.title')).toBeInTheDocument()
    })

    it('renders access management completion card', () => {
      renderComponent()
      expect(screen.getByText('overview.completion.accessManagement.title')).toBeInTheDocument()
    })

    describe('data flow step completion', () => {
      const dataFlowStep = () => {
        const heading = screen.getByRole('heading', { name: 'overview.completion.dataFlow.title' })
        return within(heading.closest('[data-testid="completionStep"]') as HTMLElement)
      }

      it('is completed with only an active storage', () => {
        mockDataSinks = [
          {
            id: 'sink-1',
            dataSinkType: 'POSTGIS',
            status: 'PROVISIONED',
            name: 'Storage 1',
            pipelineIds: [],
            inUseByPipeline: false,
            configuration: { tables: [], entityTypes: [] },
          },
        ]
        renderComponent({ dataset: makeDraftDataset({ pipelines: [] }) })
        expect(dataFlowStep().getByTestId('circleCheck')).toBeInTheDocument()
      })

      it('is not completed with only a storage scheduled for deletion', () => {
        mockDataSinks = [
          {
            id: 'sink-1',
            dataSinkType: 'POSTGIS',
            status: 'SCHEDULED_FOR_DELETION',
            name: 'Storage 1',
            pipelineIds: [],
            inUseByPipeline: false,
            configuration: { tables: [], entityTypes: [] },
          },
        ]
        renderComponent({ dataset: makeDraftDataset({ pipelines: [] }) })
        expect(dataFlowStep().getByTestId('circle')).toBeInTheDocument()
        expect(dataFlowStep().queryByTestId('circleCheck')).not.toBeInTheDocument()
      })

      it('is not completed without a pipeline, a storage or a named API', () => {
        mockDataSinks = []
        renderComponent({ dataset: makeDraftDataset({ pipelines: [] }) })
        expect(dataFlowStep().getByTestId('circle')).toBeInTheDocument()
      })
    })
  })

  describe('Data flow gating: adding and editing apis and pipelines', () => {
    const CONTENT_PERMISSIONS: PermissionName[] = [
      PERMISSION_NAMES.DATASET_READ,
      PERMISSION_NAMES.DATASET_CREATE,
      PERMISSION_NAMES.DATASET_UPDATE,
      PERMISSION_NAMES.DATASOURCE_READ,
      PERMISSION_NAMES.DATASTRUCTURE_READ,
    ]

    const namedApi = { id: 'api-1', name: 'My API', slug: 'my-api', standard: 'STA' as const }

    const getCompletionStep = (title: string) => {
      const heading = screen.getByRole('heading', { name: title })
      const step = heading.closest('[data-testid="completionStep"]')
      if (!step) throw new Error(`Completion step not found: ${title}`)
      return within(step as HTMLElement)
    }

    const dataFlowStep = () => getCompletionStep('overview.completion.dataFlow.title')
    const visualizationsStep = () => getCompletionStep('overview.completion.visualizations.title')
    // The API add moved into each storage card as a "create API" link; there is no API add button.
    const createApiLink = () => dataFlowStep().queryByRole('link', { name: 'createApi' })
    const addPipelineLink = () => dataFlowStep().queryByRole('link', { name: 'addButton' })
    // The visualizations step is hidden without a dashboard right, so no add button exists then.
    const addVisualizationButton = () =>
      screen.queryByRole('heading', { name: 'overview.completion.visualizations.title' })
        ? visualizationsStep().queryByRole('button', { name: 'addButton' })
        : null

    const openApiCardMenu = () => userEvent.click(screen.getByTestId('apiCardMenu-my-api'))

    it('shows the create API link and the pipeline add button on a DRAFT dataset for a user with all necessary permissions', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent()
      expect(createApiLink()).toBeInTheDocument()
      expect(addPipelineLink()).toBeInTheDocument()
    })

    it.each([{ dataSetStatus: 'READY' as const }, { dataSetStatus: 'AVAILABLE' as const }])(
      'hides the add controls on a $dataSetStatus dataset, even with every permission',
      ({ dataSetStatus }) => {
        mockTenantPermissions(CONTENT_PERMISSIONS)
        renderComponent({ dataset: makeDraftDataset({ dataSetStatus }) })
        expect(createApiLink()).not.toBeInTheDocument()
        expect(addPipelineLink()).not.toBeInTheDocument()
        expect(addVisualizationButton()).not.toBeInTheDocument()
      },
    )

    it('hides the add controls as soon as a non-DRAFT status is selected but not yet saved', async () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent({ dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }) })
      expect(createApiLink()).toBeInTheDocument()

      clickEditButton()
      await openStatusDropdown()
      await userEvent.click(getStatusOption('READY'))

      expect(createApiLink()).not.toBeInTheDocument()
      expect(addPipelineLink()).not.toBeInTheDocument()
      expect(addVisualizationButton()).not.toBeInTheDocument()
    })

    it('keeps the add controls hidden on a READY dataset even when DRAFT is selected', async () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent({
        dataset: makeDraftDataset({ dataSetStatus: 'READY', pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
      })

      clickEditButton()
      await openStatusDropdown()
      await userEvent.click(getStatusOption('DRAFT'))

      expect(createApiLink()).not.toBeInTheDocument()
      expect(addPipelineLink()).not.toBeInTheDocument()
      expect(addVisualizationButton()).not.toBeInTheDocument()
    })

    it('shows the create storage menu on a DRAFT dataset once the storage list is loaded', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent()
      expect(screen.getByTestId('createDataStorageButton')).toBeInTheDocument()
    })

    it('hides the create storage menu while the storage list is not loaded', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      mockIsDataSinkListLoaded = false
      renderComponent()
      expect(screen.queryByTestId('createDataStorageButton')).not.toBeInTheDocument()
    })

    it('keeps the create storage menu when a background refetch of the storage list fails', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      mockHasDataSinkRefetchFailed = true
      renderComponent()
      expect(screen.getByTestId('createDataStorageButton')).toBeInTheDocument()
    })

    it('offers the storage menu on a DRAFT dataset with DATASET_UPDATE', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent()
      expect(screen.getByRole('button', { name: 'actions.menuLabel' })).toBeInTheDocument()
    })

    it('offers no storage menu on a READY dataset', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent({ dataset: makeDraftDataset({ dataSetStatus: 'READY' }) })
      expect(screen.queryByRole('button', { name: 'actions.menuLabel' })).not.toBeInTheDocument()
    })

    it('hides the create storage menu on a READY dataset', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent({ dataset: makeDraftDataset({ dataSetStatus: 'READY' }) })
      expect(screen.queryByTestId('createDataStorageButton')).not.toBeInTheDocument()
    })

    it('hides the create storage menu without DATASET_UPDATE', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS.filter(permission => permission !== PERMISSION_NAMES.DATASET_UPDATE))
      renderComponent()
      expect(screen.queryByTestId('createDataStorageButton')).not.toBeInTheDocument()
    })

    it('shows the add visualization button on a DRAFT dataset with DATASET_DASHBOARD_UPDATE', () => {
      mockTenantPermissions([PERMISSION_NAMES.DATASET_READ, PERMISSION_NAMES.DATASET_DASHBOARD_UPDATE])
      renderComponent()
      expect(addVisualizationButton()).toBeInTheDocument()
    })

    it('hides the add visualization button for DATASET_UPDATE without DATASET_DASHBOARD_UPDATE', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent()
      expect(addVisualizationButton()).not.toBeInTheDocument()
    })

    it('hides the visualizations step without a dashboard right', () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent()
      expect(
        screen.queryByRole('heading', { name: 'overview.completion.visualizations.title' }),
      ).not.toBeInTheDocument()
    })

    it('shows the visualizations step with DATASET_DASHBOARD_READ, without the add button', () => {
      mockTenantPermissions([PERMISSION_NAMES.DATASET_READ, PERMISSION_NAMES.DATASET_DASHBOARD_READ])
      renderComponent()
      expect(screen.getByRole('heading', { name: 'overview.completion.visualizations.title' })).toBeInTheDocument()
      expect(addVisualizationButton()).not.toBeInTheDocument()
    })

    it('shows a load error with a retry instead of an empty dashboard list when the list fails', async () => {
      mockVisualizationsQuery = { data: undefined, isError: true, refetch: mockRefetchVisualizations }
      mockTenantPermissions([PERMISSION_NAMES.DATASET_READ, PERMISSION_NAMES.DATASET_DASHBOARD_READ])
      renderComponent()

      expect(visualizationsStep().getByTestId('visualizationLoadError')).toBeInTheDocument()
      expect(visualizationsStep().queryByText('empty')).not.toBeInTheDocument()
      await userEvent.click(visualizationsStep().getByRole('button', { name: 'errors.tryAgain' }))
      expect(mockRefetchVisualizations).toHaveBeenCalledTimes(1)
    })

    it('shows the view, edit and delete actions on an api card', async () => {
      mockTenantPermissions(CONTENT_PERMISSIONS)
      renderComponent({ dataset: makeDraftDataset({ namedApis: [namedApi] }) })

      await openApiCardMenu()

      expect(screen.getByTestId('apiCardMenuView-my-api')).toBeInTheDocument()
      expect(screen.getByTestId('apiCardMenuEdit-my-api')).toBeInTheDocument()
      expect(screen.getByTestId('apiCardMenuDelete-my-api')).toBeInTheDocument()
    })

    it('hides the view, edit and delete actions on an api card without DATASET_READ', async () => {
      mockTenantPermissions([PERMISSION_NAMES.DATASET_UPDATE, PERMISSION_NAMES.DATASTRUCTURE_READ])
      renderComponent({ dataset: makeDraftDataset({ namedApis: [namedApi] }) })

      await openApiCardMenu()

      expect(screen.queryByTestId('apiCardMenuView-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuEdit-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuDelete-my-api')).not.toBeInTheDocument()
    })

    it('hides the view, edit and delete actions on an api card without DATASTRUCTURE_READ', async () => {
      mockTenantPermissions([PERMISSION_NAMES.DATASET_READ, PERMISSION_NAMES.DATASET_UPDATE])
      renderComponent({ dataset: makeDraftDataset({ namedApis: [namedApi] }) })

      await openApiCardMenu()

      expect(screen.queryByTestId('apiCardMenuView-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuEdit-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuDelete-my-api')).not.toBeInTheDocument()
    })

    it('hides the edit and delete actions but keeps view on an api card without DATASET_UPDATE', async () => {
      mockTenantPermissions([PERMISSION_NAMES.DATASET_READ, PERMISSION_NAMES.DATASTRUCTURE_READ])
      renderComponent({ dataset: makeDraftDataset({ namedApis: [namedApi] }) })

      await openApiCardMenu()

      expect(screen.getByTestId('apiCardMenuView-my-api')).toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuEdit-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuDelete-my-api')).not.toBeInTheDocument()
    })
  })

  describe('Release blocked by a draft dependency', () => {
    const PIPELINE_CLOSURE_INVALID = 'urn:civitas:error:PIPELINE_CLOSURE_INVALID'

    const releaseDraftDataset = async () => {
      renderComponent({
        dataset: makeDraftDataset({ pipelines: [{ id: 'p1', name: 'Pipeline 1' }] }),
        groupCount: 1,
        roleCount: 1,
      })
      clickEditButton()

      await openStatusDropdown()
      await userEvent.click(getStatusOption('AVAILABLE'))
      fireEvent.submit(screen.getByTestId('datasetBaseInfoForm'))
    }

    it('explains the refusal and leaves the Dataset in its previous status', async () => {
      mockStageDataset.mockRejectedValueOnce(
        mockApiError(422, 'Pipeline closure validation failed', PIPELINE_CLOSURE_INVALID),
      )

      await releaseDraftDataset()

      expect(await screen.findByTestId('infoModal')).toBeInTheDocument()
      expect(screen.getByTestId('statusDropdown')).toHaveTextContent('DRAFT')
      expect(toast.error).not.toHaveBeenCalled()
    })

    it('reports the refusal when the closure only fails at release, after staging succeeded', async () => {
      mockStageDataset.mockResolvedValueOnce(undefined)
      mockReleaseDataset.mockRejectedValueOnce(
        mockApiError(422, 'Pipeline closure validation failed', PIPELINE_CLOSURE_INVALID),
      )

      await releaseDraftDataset()

      await waitFor(() => {
        expect(mockStageDataset).toHaveBeenCalledWith('test-id')
        expect(mockReleaseDataset).toHaveBeenCalledWith('test-id')
      })
      expect(await screen.findByTestId('infoModal')).toBeInTheDocument()
      expect(screen.getByTestId('statusDropdown')).toHaveTextContent('DRAFT')
      expect(toast.error).not.toHaveBeenCalled()
    })

    it('explains the refusal of the sink node check at release', async () => {
      mockStageDataset.mockResolvedValueOnce(undefined)
      mockReleaseDataset.mockRejectedValueOnce(
        mockApiError(
          400,
          "Sink node 'n-1' of Pipeline 'Pipeline 1' is not complete: it selects no table. Complete the sink nodes" +
            ' and release the data structure versions before the release',
          'urn:civitas:error:INVALID_INPUT',
        ),
      )

      await releaseDraftDataset()

      expect(await screen.findByTestId('infoModal')).toBeInTheDocument()
      expect(screen.getByTestId('statusDropdown')).toHaveTextContent('DRAFT')
      expect(toast.error).not.toHaveBeenCalled()
    })

    it('falls back to the transition toast for any other failure', async () => {
      mockStageDataset.mockRejectedValueOnce(mockApiError(500, 'Boom'))

      await releaseDraftDataset()

      await waitFor(() => expect(toast.error).toHaveBeenCalled())
      expect(screen.queryByTestId('infoModal')).not.toBeInTheDocument()
    })
  })

  describe('Dashboard sync polling', () => {
    const POLL_INTERVAL_MS = 5000
    const MAX_POLL_MS = 300_000

    beforeEach(() => {
      vi.useFakeTimers()
    })

    afterEach(() => {
      vi.useRealTimers()
    })

    // With a pipeline the Dataset may stay AVAILABLE, so the form has no unsaved status change.
    const availableDataset = (overrides: Partial<Dataset> = {}) =>
      makeDraftDataset({ dataSetStatus: 'AVAILABLE', pipelines: [{ id: 'p1', name: 'Pipeline 1' }], ...overrides })

    const renderWithClient = (dataset: Dataset) => {
      const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
      const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
      const view = render(
        <QueryClientProvider client={queryClient}>
          <DatasetOverview {...defaultProps} dataset={dataset} />
        </QueryClientProvider>,
      )
      const rerenderWith = (nextDataset: Dataset) =>
        view.rerender(
          <QueryClientProvider client={queryClient}>
            <DatasetOverview {...defaultProps} dataset={nextDataset} />
          </QueryClientProvider>,
        )
      return { invalidateQueries, rerenderWith }
    }

    it('reloads the dashboards and the Dataset while a saga of the Dataset runs', () => {
      const { invalidateQueries } = renderWithClient(availableDataset({ pendingSagaType: 'UPDATE' }))

      act(() => vi.advanceTimersByTime(POLL_INTERVAL_MS))

      expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasets/test-id/visualizations'] })
      expect(mockRefresh).toHaveBeenCalledTimes(1)
    })

    it('stops when the saga has ended', () => {
      const { rerenderWith } = renderWithClient(availableDataset({ pendingSagaType: 'UPDATE' }))
      act(() => vi.advanceTimersByTime(POLL_INTERVAL_MS))
      expect(mockRefresh).toHaveBeenCalledTimes(1)

      rerenderWith(availableDataset({ pendingSagaType: null }))
      act(() => vi.advanceTimersByTime(POLL_INTERVAL_MS * 3))

      expect(mockRefresh).toHaveBeenCalledTimes(1)
    })

    it('stops after the maximum poll time', () => {
      renderWithClient(availableDataset({ pendingSagaType: 'UPDATE' }))

      act(() => vi.advanceTimersByTime(MAX_POLL_MS))
      const refreshCount = mockRefresh.mock.calls.length
      act(() => vi.advanceTimersByTime(MAX_POLL_MS))

      expect(refreshCount).toBeGreaterThan(0)
      expect(mockRefresh).toHaveBeenCalledTimes(refreshCount)
    })

    it('does not reload the Dataset while the form has unsaved changes', async () => {
      renderWithClient(availableDataset({ pendingSagaType: 'UPDATE' }))
      clickEditButton()
      await act(async () => {
        fireEvent.change(screen.getByTestId('nameTextField'), { target: { value: 'Updated Name' } })
      })

      act(() => vi.advanceTimersByTime(POLL_INTERVAL_MS))

      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('does not poll without a saga or a dashboard in setup', () => {
      const { invalidateQueries } = renderWithClient(availableDataset())

      act(() => vi.advanceTimersByTime(POLL_INTERVAL_MS * 3))

      expect(invalidateQueries).not.toHaveBeenCalled()
      expect(mockRefresh).not.toHaveBeenCalled()
    })
  })
})
