import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { createRef } from 'react'
import { toast } from 'sonner'
import { beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import messages from '@/messages/de.json'
import { type DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'

import { DataStorageMenu } from './DataStorageMenu'

const { mockDeleteAsync, mockRefresh } = vi.hoisted(() => ({ mockDeleteAsync: vi.fn(), mockRefresh: vi.fn() }))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useDeleteDataSink: () => ({ mutateAsync: mockDeleteAsync, isPending: false }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: mockRefresh }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => ({ canReadDatastructures: true }),
}))

vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  PIPELINES_QUERY_KEY: 'pipelines',
  useGetPipelines: () => ({ data: { data: [] } }),
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

const texts = messages.dataStorages

const storage = {
  id: 'sink-frost',
  dataSetId: 'dataset-1',
  name: 'Test Storage 1',
  description: 'Holds sensor data',
  pipelineIds: [],
  dataSinkType: DATASINK_TYPES.FROST,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: { tables: [], entityTypes: [] },
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
} satisfies DataSink

const fallbackFocusRef = createRef<HTMLHeadingElement>()

let queryClient: QueryClient

const renderMenu = (dataSink: DataSink = storage) =>
  render(
    <QueryClientProvider client={queryClient}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <h4 ref={fallbackFocusRef} tabIndex={-1}>
          Storages & APIs
        </h4>
        <DataStorageMenu datasetId="dataset-1" dataSink={dataSink} fallbackFocusRef={fallbackFocusRef} />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const notProvisioned: DataSink = {
  ...storage,
  status: DATASINK_STATUS.CONFIGURED,
  configuration: { tables: [], entityTypes: [] },
}

const openDelete = async () => {
  await userEvent.click(menuButton())
  await userEvent.click(screen.getByRole('menuitem', { name: texts.actions.delete }))
  return screen.findByRole('dialog', { name: texts.deleteConfirm.title })
}

const menuButton = () => screen.getByRole('button', { name: 'Aktionen für Test Storage 1' })

describe('DataStorageMenu', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockDeleteAsync.mockResolvedValue({ data: undefined })
    queryClient = new QueryClient()
  })

  it('opens the edit modal of the storage filled with its values', async () => {
    renderMenu()
    await userEvent.click(menuButton())
    await userEvent.click(screen.getByRole('menuitem', { name: texts.actions.edit }))

    expect(screen.getByRole('heading', { name: 'Sensordaten-Speicher bearbeiten' })).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: /^Name\s*\*$/ })).toHaveValue('Test Storage 1')
    expect(screen.getByRole('textbox', { name: /^Beschreibung/ })).toHaveValue('Holds sensor data')
  })

  it('gives the focus back to the menu button when the modal closes', async () => {
    renderMenu()
    await userEvent.click(menuButton())
    await userEvent.click(screen.getByRole('menuitem', { name: texts.actions.edit }))
    await userEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))

    expect(menuButton()).toHaveFocus()
  })

  describe('delete', () => {
    it('deletes a storage without provisioned data after the confirmation and moves the focus to the list', async () => {
      renderMenu(notProvisioned)
      const dialog = await openDelete()
      expect(dialog).toHaveTextContent('Der Datenspeicher „Test Storage 1“ wird sofort gelöscht.')
      await userEvent.click(within(dialog).getByRole('button', { name: texts.deleteConfirm.confirm }))

      await waitFor(() => expect(toast.success).toHaveBeenCalledWith(texts.messages.deleteSuccess))
      expect(mockDeleteAsync).toHaveBeenCalledWith({
        datasetId: 'dataset-1',
        dataSinkId: 'sink-frost',
        isDataLossConfirmed: false,
      })
      expect(mockRefresh).toHaveBeenCalled()
      expect(fallbackFocusRef.current).toHaveFocus()
    })

    it('reloads the dataset and its Layers after a delete', async () => {
      const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
      renderMenu()
      const dialog = await openDelete()
      await userEvent.click(within(dialog).getByRole('button', { name: texts.deleteConfirm.confirm }))

      await waitFor(() => expect(toast.success).toHaveBeenCalled())
      expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasets'] })
      expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['layers'] })
    })

    it('schedules a provisioned storage for deletion and confirms the data loss', async () => {
      renderMenu()
      const dialog = await openDelete()
      expect(dialog).toHaveTextContent('wird bei der nächsten Freigabe des Datensatzes entfernt')
      await userEvent.click(within(dialog).getByRole('button', { name: texts.deleteConfirm.confirm }))

      await waitFor(() => expect(toast.success).toHaveBeenCalledWith(texts.messages.scheduledSuccess))
      expect(mockDeleteAsync).toHaveBeenCalledWith(expect.objectContaining({ isDataLossConfirmed: true }))
      expect(menuButton()).toHaveFocus()
    })

    it('confirms the data loss for a storage with a provisioned table', async () => {
      const table = {
        id: 'table-1',
        dataSetId: 'dataset-1',
        dataSinkId: 'sink-frost',
        name: 'roads',
        status: DATASINK_STATUS.PROVISIONED,
        inUseByLayer: false,
        createdAt: '2026-01-01',
        modifiedAt: '2026-01-01',
      }
      renderMenu({ ...notProvisioned, configuration: { tables: [table], entityTypes: [] } })
      const dialog = await openDelete()
      await userEvent.click(within(dialog).getByRole('button', { name: texts.deleteConfirm.confirm }))

      await waitFor(() =>
        expect(mockDeleteAsync).toHaveBeenCalledWith(expect.objectContaining({ isDataLossConfirmed: true })),
      )
    })

    it('sends nothing when the user cancels', async () => {
      renderMenu()
      const dialog = await openDelete()
      await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }))

      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
      expect(mockDeleteAsync).not.toHaveBeenCalled()
      expect(menuButton()).toHaveFocus()
    })

    it('does not offer to delete a storage that a pipeline uses', async () => {
      renderMenu({ ...storage, pipelineIds: ['pipeline-1'] })
      await userEvent.click(menuButton())
      expect(screen.getByRole('menuitem', { name: texts.actions.delete })).toHaveAttribute('aria-disabled', 'true')
    })

    it.each([
      [
        'a pipeline that linked the storage meanwhile',
        mockApiError(
          409,
          'Cannot delete Data sink: remove it from its Pipelines first',
          'urn:civitas:error:RESOURCE_IN_USE',
        ),
        texts.messages.deleteInUse,
        true,
      ],
      [
        'a storage that is already scheduled for deletion',
        mockApiError(
          409,
          'The Data storage is already scheduled for deletion at the next release',
          'urn:civitas:error:RESOURCE_IN_USE',
        ),
        texts.messages.deleteChanged,
        true,
      ],
      ['a storage that is gone', mockApiError(404, 'not found'), texts.messages.deleteChanged, true],
      [
        'a storage that holds data meanwhile',
        mockApiError(409, 'Confirm the data loss', 'urn:civitas:error:REMOVAL_NOT_CONFIRMED'),
        texts.messages.deleteChanged,
        true,
      ],
      [
        'a dataset that is no draft',
        mockApiError(400, '', 'urn:civitas:error:DATASET_NOT_EDITABLE'),
        messages.pipelineEditor.header.notDraftError,
        false,
      ],
      [
        'a dataset that is being processed',
        mockApiError(409, '', 'urn:civitas:error:SAGA_IN_FLIGHT'),
        messages.pipelineEditor.header.sagaInFlightError,
        false,
      ],
      ['any other error', mockApiError(500, 'boom'), texts.messages.deleteError, false],
    ])('reports %s', async (_case, error, message, isReloaded) => {
      mockDeleteAsync.mockRejectedValue(error)
      renderMenu()
      const dialog = await openDelete()
      await userEvent.click(within(dialog).getByRole('button', { name: texts.deleteConfirm.confirm }))

      await waitFor(() => expect(toast.error).toHaveBeenCalledWith(message))
      expect(toast.success).not.toHaveBeenCalled()
      expect(mockRefresh).toHaveBeenCalledTimes(isReloaded ? 1 : 0)
      await waitFor(() => expect(menuButton()).toHaveFocus())
    })
  })
})
