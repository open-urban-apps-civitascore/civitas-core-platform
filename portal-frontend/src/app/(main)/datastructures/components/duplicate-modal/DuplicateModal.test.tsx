import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import messages from '@/messages/de.json'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructuresListData } from '@/types/datastructures'

import { DuplicateModal } from './DuplicateModal'

const { mockMutateAsync, mockMutateAsDatastructureAsync, mockMutationState } = vi.hoisted(() => ({
  mockMutateAsync: vi.fn(),
  mockMutateAsDatastructureAsync: vi.fn(),
  mockMutationState: { isPending: false, isPendingAsDatastructure: false },
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useDuplicateDatastructureVersion: () => ({
    mutateAsync: mockMutateAsync,
    isPending: mockMutationState.isPending,
  }),
  useDuplicateDatastructureVersionAsDatastructure: () => ({
    mutateAsync: mockMutateAsDatastructureAsync,
    isPending: mockMutationState.isPendingAsDatastructure,
  }),
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const DATASTRUCTURE_ID = 'ds-1'
const SOURCE_VERSION_ID = 'version-1-0-0'

const versionRow = (
  id: string,
  versionNumber: string | null,
  status: DatastructuresListData['status'] = 'AVAILABLE',
): DatastructuresListData => ({
  id,
  name: versionNumber ? `Version ${versionNumber}` : '-',
  description: '-',
  status,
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
    versionRow('version-draft', null, 'DRAFT'),
    versionRow('version-2-0-0', '2.0.0'),
    versionRow('version-1-1-0', '1.1.0'),
    versionRow(SOURCE_VERSION_ID, '1.0.0'),
  ],
}

const onClose = vi.fn()
const onVersionCreated = vi.fn()
const onDatastructureCreated = vi.fn()

const mockCurrentUser = (canEdit: boolean, canCreateDatastructure: boolean) => {
  const editAssignments = canEdit
    ? [{ scopeType: 'DATASTRUCTURE', scopeId: DATASTRUCTURE_ID, permissions: [PERMISSION_NAMES.DATASTRUCTURE_UPDATE] }]
    : []
  const createAssignments = canCreateDatastructure
    ? [{ scopeType: 'TENANT', scopeId: null, permissions: [PERMISSION_NAMES.DATASTRUCTURE_CREATE] }]
    : []
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'test.user1',
      email: 'test.user1@test.com',
      title: 'MR' as const,
      firstName: 'Test',
      lastName: 'User 1',
      assignments: [...editAssignments, ...createAssignments],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

const renderModal = (type: DatastructuresListData['type'] = 'CUSTOM') =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <DuplicateModal
        datastructure={{ ...datastructure, type }}
        initialSourceVersionId={SOURCE_VERSION_ID}
        onClose={onClose}
        onVersionCreated={onVersionCreated}
        onDatastructureCreated={onDatastructureCreated}
      />
    </NextIntlClientProvider>,
  )

const createVersionButton = () => screen.getByRole('button', { name: 'Version erstellen' })
const cancelButton = () => screen.getByRole('button', { name: 'Abbrechen' })
const closeButton = () => screen.getByRole('button', { name: 'Close' })
const errors = messages.datastructureVersions.errors
const sourceSelect = () => screen.getByRole('combobox', { name: 'Basierend auf' })
const newVersionCard = () => screen.queryByRole('radio', { name: /^Neue Version/ })
const newDatastructureCard = () => screen.queryByRole('radio', { name: /^Neue Datenstruktur/ })
const createDatastructureButton = () => screen.getByRole('button', { name: 'Datenstruktur erstellen' })
const nameField = () => screen.getByRole('textbox', { name: /^Name/ })
const descriptionField = () => screen.getByRole('textbox', { name: /^Beschreibung/ })
const commonErrors = messages.common.errors

const chooseSource = async (option: RegExp) => {
  await userEvent.click(sourceSelect())
  await userEvent.click(screen.getByRole('option', { name: option }))
}

describe('DuplicateModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockMutationState.isPending = false
    mockMutationState.isPendingAsDatastructure = false
    mockCurrentUser(true, true)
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

  it('shows the clicked version with its status as the source', () => {
    renderModal()

    expect(sourceSelect()).toHaveTextContent(/^Version 1\.0\.0Verfügbar$/)
  })

  it('marks only the highest numbered version as the latest and shows the status of each version', async () => {
    renderModal()

    await userEvent.click(sourceSelect())

    const options = screen.getAllByRole('option')
    expect(options.map(option => option.textContent)).toEqual([
      'EntwurfEntwurf',
      'Version 2.0.0NeuesteVerfügbar',
      'Version 1.1.0Verfügbar',
      'Version 1.0.0Verfügbar',
    ])
  })

  it('shows the latest badge in the trigger for the latest version', async () => {
    renderModal()

    await chooseSource(/^Version 2\.0\.0/)

    expect(within(sourceSelect()).getByText('Neueste')).toBeInTheDocument()
  })

  it('counts the minor within the major of the chosen source version and copies that version', async () => {
    mockMutateAsync.mockResolvedValue({ data: { id: 'version-2-1-0' } })
    renderModal()

    await chooseSource(/^Version 2\.0\.0/)

    expect(screen.getByRole('radio', { name: /^Minor/ }).closest('label')).toHaveTextContent('2.1.0')
    expect(screen.getByRole('radio', { name: /^Major/ }).closest('label')).toHaveTextContent('3.0.0')

    await userEvent.click(createVersionButton())

    expect(mockMutateAsync).toHaveBeenCalledWith({
      data: { versionIncrement: 'MINOR' },
      endpoint: `/datastructures/${DATASTRUCTURE_ID}/versions/version-2-0-0/duplicate`,
    })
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

  it('hides the error text after another source version is chosen', async () => {
    mockMutateAsync.mockRejectedValue(mockApiError(409, 'Missing', 'urn:civitas:error:MODEL_MISSING'))
    renderModal()
    await userEvent.click(createVersionButton())
    expect(await screen.findByRole('alert')).toBeInTheDocument()

    await chooseSource(/^Version 1\.1\.0/)

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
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

  it('does not close and locks its buttons and inputs while a new version is made', async () => {
    mockMutationState.isPending = true
    renderModal()

    await userEvent.click(closeButton())
    await userEvent.keyboard('{Escape}')

    expect(onClose).not.toHaveBeenCalled()
    expect(cancelButton()).toBeDisabled()
    expect(createVersionButton()).toBeDisabled()
    expect(sourceSelect()).toBeDisabled()
    expect(newDatastructureCard()).toBeDisabled()
    expect(screen.getByRole('radio', { name: /^Minor/ })).toBeDisabled()
  })

  it('does not close and locks its buttons and inputs while a new data structure is made', async () => {
    mockMutationState.isPendingAsDatastructure = true
    renderModal('STANDARD')

    await userEvent.click(closeButton())
    await userEvent.keyboard('{Escape}')

    expect(onClose).not.toHaveBeenCalled()
    expect(cancelButton()).toBeDisabled()
    expect(createDatastructureButton()).toBeDisabled()
    expect(sourceSelect()).toBeDisabled()
    expect(newDatastructureCard()).toBeDisabled()
    expect(nameField()).toBeDisabled()
    expect(descriptionField()).toBeDisabled()
  })

  it('offers a new version and a new data structure and starts with a new version', () => {
    renderModal()

    expect(newVersionCard()).toBeChecked()
    expect(newVersionCard()?.closest('label')).toHaveTextContent(
      'Wird als nächste Version von Test Data structure erstellt',
    )
    expect(newDatastructureCard()).not.toBeChecked()
    expect(newDatastructureCard()?.closest('label')).toHaveTextContent(
      'Wird als eigenständige Kopie ohne Bezug zu Test Data structure erstellt',
    )
  })

  it('shows the form instead of the version jump after a click on new data structure', async () => {
    renderModal()

    await userEvent.click(screen.getByRole('radio', { name: /^Neue Datenstruktur/ }))

    expect(screen.queryByRole('radio', { name: /^Minor/ })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Neue Datenstruktur' })).toBeInTheDocument()
    expect(nameField()).toHaveValue('Test Data structure – Kopie')
    expect(descriptionField()).toHaveValue('')
    expect(descriptionField()).toHaveAttribute('placeholder', 'Wofür wird diese Datenstruktur verwendet?')
    expect(screen.getByText('Neue Datenstruktur startet als Entwurf')).toBeInTheDocument()
    expect(createDatastructureButton()).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Version erstellen' })).not.toBeInTheDocument()
  })

  it('locks the new version for a standard data structure and starts with a new data structure', () => {
    renderModal('STANDARD')

    expect(newVersionCard()).toBeDisabled()
    expect(newDatastructureCard()).toBeChecked()
    expect(nameField()).toBeInTheDocument()
  })

  it('does not offer a new data structure without the permission to create one', () => {
    mockCurrentUser(true, false)
    renderModal()

    expect(newVersionCard()).toBeChecked()
    expect(newDatastructureCard()).not.toBeInTheDocument()
  })

  it('does not offer a new version without the permission to edit the data structure', () => {
    mockCurrentUser(false, true)
    renderModal()

    expect(newVersionCard()).not.toBeInTheDocument()
    expect(newDatastructureCard()).toBeChecked()
  })

  it('creates a new data structure from the source version and closes', async () => {
    const createdDatastructure = { id: 'new-datastructure' }
    mockMutateAsDatastructureAsync.mockResolvedValue({ data: createdDatastructure })
    renderModal()
    await userEvent.click(screen.getByRole('radio', { name: /^Neue Datenstruktur/ }))

    await userEvent.type(descriptionField(), 'Test description of the copy')
    await userEvent.click(createDatastructureButton())

    expect(mockMutateAsDatastructureAsync).toHaveBeenCalledWith({
      data: { name: 'Test Data structure – Kopie', description: 'Test description of the copy' },
      endpoint: `/datastructures/${DATASTRUCTURE_ID}/versions/${SOURCE_VERSION_ID}/duplicate-as-datastructure`,
    })
    expect(mockMutateAsync).not.toHaveBeenCalled()
    expect(onDatastructureCreated).toHaveBeenCalledWith(createdDatastructure)
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it.each([
    ['the name', nameField, commonErrors.nameRequired],
    ['the description', descriptionField, commonErrors.descriptionRequired],
  ])('names the missing value and sends nothing without %s', async (_case, field, message) => {
    renderModal('STANDARD')
    await userEvent.type(descriptionField(), 'Test description of the copy')

    await userEvent.clear(field())
    await userEvent.click(createDatastructureButton())

    expect(await screen.findByText(message)).toBeInTheDocument()
    expect(mockMutateAsDatastructureAsync).not.toHaveBeenCalled()
  })

  it('stays open and names the reason when the new data structure cannot be created', async () => {
    mockMutateAsDatastructureAsync.mockRejectedValue(
      mockApiError(400, 'Refused', 'urn:civitas:error:MODEL_REFERENCE_NOT_AVAILABLE'),
    )
    renderModal('STANDARD')
    await userEvent.type(descriptionField(), 'Test description of the copy')

    await userEvent.click(createDatastructureButton())

    expect(await screen.findByRole('alert')).toHaveTextContent(errors.duplicationReferenceUnavailable)
    expect(onDatastructureCreated).not.toHaveBeenCalled()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('hides the error text after another create option is chosen', async () => {
    mockMutateAsync.mockRejectedValue(mockApiError(409, 'Missing', 'urn:civitas:error:MODEL_MISSING'))
    renderModal()
    await userEvent.click(createVersionButton())
    expect(await screen.findByRole('alert')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('radio', { name: /^Neue Datenstruktur/ }))

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
