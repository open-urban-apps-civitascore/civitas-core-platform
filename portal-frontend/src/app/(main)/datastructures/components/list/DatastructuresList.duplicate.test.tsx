import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import messages from '@/messages/de.json'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructuresListData } from '@/types/datastructures'

import { DatastructuresList } from './DatastructuresList'

const { mockDuplicateMutateAsync, mockDuplicateAsDatastructureMutateAsync, mockPush, mockRefresh } = vi.hoisted(() => ({
  mockDuplicateMutateAsync: vi.fn(),
  mockDuplicateAsDatastructureMutateAsync: vi.fn(),
  mockPush: vi.fn(),
  mockRefresh: vi.fn(),
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useDeleteDatastructure: () => ({ mutate: vi.fn(), isPending: false }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useDeleteDatastructureVersion: () => ({ mutate: vi.fn(), isPending: false }),
  useDuplicateDatastructureVersion: () => ({ mutateAsync: mockDuplicateMutateAsync, isPending: false }),
  useDuplicateDatastructureVersionAsDatastructure: () => ({
    mutateAsync: mockDuplicateAsDatastructureMutateAsync,
    isPending: false,
  }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush, refresh: mockRefresh }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/datastructures',
}))

vi.mock('@/hooks/use-query-params', () => ({
  useQueryParams: () => ({
    setSortingParams: vi.fn(),
    setPaginationParams: vi.fn(),
    setSearchParam: vi.fn(),
    setTotalPages: vi.fn(),
    pageIndex: 0,
    pageSize: 10,
    sorting: [],
    search: '',
    totalPages: 1,
  }),
}))

const DATASTRUCTURE_ID = '00000000-0000-0000-0000-000000000001'
const VERSION_ID = '00000000-0000-0000-0000-000000000011'

const datastructures: DatastructuresListData[] = [
  {
    id: DATASTRUCTURE_ID,
    name: 'Test Data structure',
    description: 'Test description',
    status: null,
    type: 'CUSTOM',
    origin: null,
    versionNumber: '1.0.0',
    versions: [
      {
        id: VERSION_ID,
        name: 'Version 1.0.0',
        description: '-',
        status: 'AVAILABLE',
        type: null,
        origin: null,
        versionNumber: '1.0.0',
        versions: [],
      },
    ],
  },
]

const mockCurrentUser = () => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'test.user1',
      email: 'test.user1@test.com',
      title: 'MR' as const,
      firstName: 'Test',
      lastName: 'User 1',
      assignments: [
        { scopeType: 'DATASTRUCTURE', scopeId: DATASTRUCTURE_ID, permissions: [PERMISSION_NAMES.DATASTRUCTURE_UPDATE] },
        { scopeType: 'TENANT', scopeId: null, permissions: [PERMISSION_NAMES.DATASTRUCTURE_CREATE] },
      ],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

const renderList = () =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <DatastructuresList datastructures={datastructures} rowCount={1} />
    </NextIntlClientProvider>,
  )

const openDuplicateModal = async () => {
  const datastructureRow = screen.getAllByRole('row')[1]
  fireEvent.click(within(within(datastructureRow).getByTestId('expanderCell')).getByRole('button'))
  const versionRow = screen.getAllByRole('row')[2]
  await userEvent.click(within(versionRow).getByRole('button', { name: 'Open menu' }))
  await userEvent.click(await screen.findByText('Version duplizieren'))
}

describe('DatastructuresList duplication', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockCurrentUser()
  })

  it('opens the duplicate modal for the clicked version', async () => {
    renderList()

    await openDuplicateModal()

    expect(screen.getByRole('heading', { name: 'Duplizieren' })).toBeInTheDocument()
    expect(screen.getByRole('radio', { name: /^Minor/ }).closest('label')).toHaveTextContent('1.1.0')
  })

  it('stays on the list and refreshes it after a new version is created', async () => {
    mockDuplicateMutateAsync.mockResolvedValue({ data: { id: 'new-version' } })
    renderList()
    await openDuplicateModal()

    await userEvent.click(screen.getByRole('button', { name: 'Version erstellen' }))

    expect(mockDuplicateMutateAsync).toHaveBeenCalledWith({
      data: { versionIncrement: 'MINOR' },
      endpoint: `/datastructures/${DATASTRUCTURE_ID}/versions/${VERSION_ID}/duplicate`,
    })
    expect(toast.success).toHaveBeenCalledWith(messages.datastructureVersions.messages.duplicateSuccess)
    expect(mockRefresh).toHaveBeenCalled()
    expect(mockPush).not.toHaveBeenCalled()
    expect(screen.queryByRole('heading', { name: 'Duplizieren' })).not.toBeInTheDocument()
  })

  it('stays on the list and refreshes it after a new data structure is created', async () => {
    mockDuplicateAsDatastructureMutateAsync.mockResolvedValue({ data: { id: 'new-datastructure' } })
    renderList()
    await openDuplicateModal()

    await userEvent.click(screen.getByRole('radio', { name: /^Neue Datenstruktur/ }))
    await userEvent.type(screen.getByRole('textbox', { name: /^Beschreibung/ }), 'Test description of the copy')
    await userEvent.click(screen.getByRole('button', { name: 'Datenstruktur erstellen' }))

    expect(mockDuplicateAsDatastructureMutateAsync).toHaveBeenCalledWith({
      data: { name: 'Test Data structure – Kopie', description: 'Test description of the copy' },
      endpoint: `/datastructures/${DATASTRUCTURE_ID}/versions/${VERSION_ID}/duplicate-as-datastructure`,
    })
    expect(toast.success).toHaveBeenCalledWith('Datenstruktur wurde erfolgreich angelegt')
    expect(mockRefresh).toHaveBeenCalled()
    expect(mockPush).not.toHaveBeenCalled()
    expect(screen.queryByRole('heading', { name: 'Duplizieren' })).not.toBeInTheDocument()
  })
})
