import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import messages from '@/messages/de.json'
import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from '@/types/common'
import { type DataSink, DATASINK_TYPES } from '@/types/datasinks'

import { DataStorageModal } from './DataStorageModal'

const { mockMutateAsync, mockMutationState } = vi.hoisted(() => ({
  mockMutateAsync: vi.fn(),
  mockMutationState: { isPending: false },
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: mockMutateAsync, isPending: mockMutationState.isPending }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

const DATASET_ID = 'ds-1'
const texts = messages.dataStorages
const onClose = vi.fn()
let queryClient: QueryClient

const renderModal = (
  dataSinkType: keyof typeof DATASINK_TYPES = DATASINK_TYPES.FROST,
  onCreated?: (dataSink: DataSink) => void,
) =>
  render(
    <QueryClientProvider client={queryClient}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <DataStorageModal datasetId={DATASET_ID} dataSinkType={dataSinkType} onClose={onClose} onCreated={onCreated} />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const nameField = () => screen.getByRole('textbox', { name: /^Name/ })
const descriptionField = () => screen.getByRole('textbox', { name: /^Beschreibung/ })
const createButton = () => screen.getByRole('button', { name: texts.modal.create })
const cancelButton = () => screen.getByRole('button', { name: 'Abbrechen' })

const submitWithName = async (name: string) => {
  await userEvent.type(nameField(), name)
  await userEvent.click(createButton())
}

describe('DataStorageModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockMutationState.isPending = false
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-1' } })
    queryClient = new QueryClient()
  })

  it('shows the type in the title and the API it is for as subtitle', () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    expect(screen.getByRole('heading', { name: 'NGSI-Speicher erstellen' })).toBeInTheDocument()
    expect(screen.getByText(texts.typeSubtitles.NGSI_LD)).toBeInTheDocument()
  })

  it('requires a name and sends nothing without one', async () => {
    renderModal()
    await submitWithName('   ')
    expect(await screen.findByText(messages.common.errors.nameRequired)).toBeInTheDocument()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('limits the name and the description to their maximum lengths', () => {
    renderModal()
    expect(nameField()).toHaveAttribute('maxLength', String(MAX_NAME_LENGTH))
    expect(descriptionField()).toHaveAttribute('maxLength', String(MAX_DESCRIPTION_LENGTH))
  })

  it('creates the storage of its type with the trimmed name and description, then closes', async () => {
    renderModal()
    await userEvent.type(nameField(), '  Test Storage 1  ')
    await userEvent.type(descriptionField(), '  Holds sensor data  ')
    await userEvent.click(createButton())

    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(mockMutateAsync).toHaveBeenCalledWith({
      datasetId: DATASET_ID,
      data: { dataSinkType: DATASINK_TYPES.FROST, name: 'Test Storage 1', description: 'Holds sensor data' },
    })
    expect(toast.success).toHaveBeenCalledWith(texts.messages.createSuccess)
  })

  it('reports the created storage once to onCreated', async () => {
    const createdStorage = { id: 'sink-1', dataSinkType: DATASINK_TYPES.FROST, name: 'Test Storage 1' } as DataSink
    mockMutateAsync.mockResolvedValue({ data: createdStorage })
    const onCreated = vi.fn()
    renderModal(DATASINK_TYPES.FROST, onCreated)
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(onCreated).toHaveBeenCalledTimes(1)
    expect(onCreated).toHaveBeenCalledWith(createdStorage)
  })

  it('does not report a storage to onCreated when creating it fails', async () => {
    mockMutateAsync.mockRejectedValue(mockApiError(500, 'boom'))
    const onCreated = vi.fn()
    renderModal(DATASINK_TYPES.FROST, onCreated)
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(toast.error).toHaveBeenCalled())
    expect(onCreated).not.toHaveBeenCalled()
  })

  it('sends no description when the user leaves it empty', async () => {
    renderModal()
    await submitWithName('Test Storage 1')
    await waitFor(() => expect(mockMutateAsync).toHaveBeenCalled())
    expect(mockMutateAsync.mock.calls[0][0].data.description).toBeUndefined()
  })

  it('sends nothing when the user cancels', async () => {
    renderModal()
    await userEvent.type(nameField(), 'Test Storage 1')
    await userEvent.click(cancelButton())
    expect(onClose).toHaveBeenCalled()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('reports an existing storage of the type, reloads the list and stays open', async () => {
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
    mockMutateAsync.mockRejectedValue(
      mockApiError(
        409,
        'This dataset already has a FROST Data storage',
        'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION',
      ),
    )
    renderModal()
    await submitWithName('Test Storage 1')

    await waitFor(() =>
      expect(toast.error).toHaveBeenCalledWith('Dieser Datensatz hat bereits einen Sensordaten-Speicher.'),
    )
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasinks', DATASET_ID] })
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.getByTestId('dataStorageModal')).toBeInTheDocument()
  })

  it.each([
    [
      'a dataset that is no draft',
      mockApiError(400, '', 'urn:civitas:error:DATASET_NOT_EDITABLE'),
      messages.pipelineEditor.header.notDraftError,
    ],
    [
      'a dataset that is being processed',
      mockApiError(409, '', 'urn:civitas:error:SAGA_IN_FLIGHT'),
      messages.pipelineEditor.header.sagaInFlightError,
    ],
    ['any other error', mockApiError(500, 'boom'), texts.messages.createError],
  ])('reports %s and stays open', async (_case, error, expectedText) => {
    mockMutateAsync.mockRejectedValue(error)
    renderModal()
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expectedText))
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.getByTestId('dataStorageModal')).toBeInTheDocument()
  })

  it('cannot be cancelled while the storage is being created', () => {
    mockMutationState.isPending = true
    renderModal()
    expect(cancelButton()).toBeDisabled()
    expect(createButton()).toBeDisabled()
  })

  it('closes on Escape and on the close button', async () => {
    renderModal()
    await userEvent.keyboard('{Escape}')
    expect(onClose).toHaveBeenCalledTimes(1)

    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(onClose).toHaveBeenCalledTimes(2)
  })

  it('does not close on Escape or the close button while the storage is being created', async () => {
    mockMutationState.isPending = true
    renderModal()
    await userEvent.keyboard('{Escape}')
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(onClose).not.toHaveBeenCalled()
  })
})
