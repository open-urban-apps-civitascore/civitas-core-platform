import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import messages from '@/messages/de.json'
import { DatastructuresListData } from '@/types/datastructures'

import { DuplicateModal } from './DuplicateModal'

const { mockMutateAsync, mockMutationState } = vi.hoisted(() => ({
  mockMutateAsync: vi.fn(),
  mockMutationState: { isPending: false },
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useDuplicateDatastructureVersion: () => ({
    mutateAsync: mockMutateAsync,
    isPending: mockMutationState.isPending,
  }),
}))

const DATASTRUCTURE_ID = 'ds-1'
const SOURCE_VERSION_ID = 'version-1-0-0'

const versionRow = (id: string, versionNumber: string): DatastructuresListData => ({
  id,
  name: `Version ${versionNumber}`,
  description: '-',
  status: 'AVAILABLE',
  type: null,
  origin: null,
  versionNumber,
  versions: [],
})

const datastructure: DatastructuresListData = {
  id: DATASTRUCTURE_ID,
  name: 'Test Data structure',
  description: 'Test description',
  status: null,
  type: 'CUSTOM',
  origin: null,
  versionNumber: '2.0.0',
  versions: [
    versionRow('version-2-0-0', '2.0.0'),
    versionRow('version-1-1-0', '1.1.0'),
    versionRow(SOURCE_VERSION_ID, '1.0.0'),
  ],
}

const onClose = vi.fn()
const onVersionCreated = vi.fn()

const renderModal = () =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <DuplicateModal
        datastructure={datastructure}
        initialSourceVersionId={SOURCE_VERSION_ID}
        onClose={onClose}
        onVersionCreated={onVersionCreated}
      />
    </NextIntlClientProvider>,
  )

const createVersionButton = () => screen.getByRole('button', { name: 'Version erstellen' })
const cancelButton = () => screen.getByRole('button', { name: 'Abbrechen' })
const closeButton = () => screen.getByRole('button', { name: 'Close' })
const errors = messages.datastructureVersions.errors

describe('DuplicateModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockMutationState.isPending = false
  })

  it('shows the title, the hints and the next major and the next minor of the source version', () => {
    renderModal()

    expect(screen.getByRole('heading', { name: 'Duplizieren' })).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: /^Major/ }).closest('label')).toHaveTextContent('3.0.0')
    expect(screen.getByRole('radio', { name: /^Minor/ }).closest('label')).toHaveTextContent('1.2.0')
    expect(screen.getByRole('radio', { name: /^Minor/ })).toBeChecked()
    expect(screen.getByText('Neue Version startet als Entwurf')).toBeInTheDocument()
  })

  it('creates a minor version of the source version and closes', async () => {
    const createdVersion = { id: 'version-1-2-0' }
    mockMutateAsync.mockResolvedValue({ data: createdVersion })
    renderModal()

    await userEvent.click(createVersionButton())

    expect(mockMutateAsync).toHaveBeenCalledWith({
      data: { versionIncrement: 'MINOR' },
      endpoint: `/datastructures/${DATASTRUCTURE_ID}/versions/${SOURCE_VERSION_ID}/duplicate`,
    })
    expect(onVersionCreated).toHaveBeenCalledWith(createdVersion)
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('creates a major version after a click on major', async () => {
    mockMutateAsync.mockResolvedValue({ data: { id: 'version-3-0-0' } })
    renderModal()

    await userEvent.click(screen.getByRole('radio', { name: /^Major/ }))
    await userEvent.click(createVersionButton())

    expect(mockMutateAsync).toHaveBeenCalledWith(expect.objectContaining({ data: { versionIncrement: 'MAJOR' } }))
  })

  it.each([
    ['the permission is missing', mockApiError(403, 'Forbidden'), errors.duplicationForbidden],
    [
      'a reference cannot be used',
      mockApiError(400, 'Refused', 'urn:civitas:error:MODEL_REFERENCE_NOT_AVAILABLE'),
      errors.duplicationReferenceUnavailable,
    ],
    [
      'the model is missing',
      mockApiError(409, 'Missing', 'urn:civitas:error:MODEL_MISSING'),
      errors.duplicationModelMissing,
    ],
    [
      'the number was just taken',
      mockApiError(409, 'Version 1.2.0 already exists', 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'),
      errors.duplicationNumberTaken,
    ],
    [
      'the model registry cannot be reached',
      mockApiError(503, 'Unavailable', 'urn:civitas:error:REGISTRY_UNAVAILABLE'),
      errors.duplicationRegistryUnavailable,
    ],
    ['of any other reason', new Error('request failed'), errors.duplicationError],
  ])('stays open and names the reason when the copy fails because %s', async (_case, error, message) => {
    mockMutateAsync.mockRejectedValue(error)
    renderModal()

    await userEvent.click(createVersionButton())

    expect(await screen.findByRole('alert')).toHaveTextContent(message)
    expect(screen.getByTestId('duplicateModal')).toBeInTheDocument()
    expect(onVersionCreated).not.toHaveBeenCalled()
    expect(onClose).not.toHaveBeenCalled()
  })

  it.each([
    ['cancel', cancelButton],
    ['the close button', closeButton],
  ])('closes without a copy on %s', async (_case, button) => {
    renderModal()

    await userEvent.click(button())

    expect(onClose).toHaveBeenCalledTimes(1)
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('does not close and locks its buttons while the copy is made', async () => {
    mockMutationState.isPending = true
    renderModal()

    await userEvent.click(closeButton())
    await userEvent.keyboard('{Escape}')

    expect(onClose).not.toHaveBeenCalled()
    expect(cancelButton()).toBeDisabled()
    expect(createVersionButton()).toBeDisabled()
  })
})
