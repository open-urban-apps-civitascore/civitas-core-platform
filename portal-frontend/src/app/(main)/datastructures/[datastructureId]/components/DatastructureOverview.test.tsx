import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { Suspense, use, useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { useRegisterUnsavedChanges } from '@/hooks/use-register-unsaved-changes'
import { PERMISSION_NAMES, PermissionName } from '@/types/currentUser'

import { DatastructureOverview } from './DatastructureOverview'

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const mockPush = vi.fn()
const mockReplace = vi.fn()
const mockRefresh = vi.fn()
let mockSearchParams = new URLSearchParams()

vi.mock('next/navigation', () => ({
  useRouter: () => ({
    push: mockPush,
    replace: mockReplace,
    refresh: mockRefresh,
  }),
  useSearchParams: () => mockSearchParams,
  usePathname: () => '/datastructures/test-id',
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const mockForm = {
  formState: { isDirty: false, errors: {}, dirtyFields: {} },
  reset: vi.fn(),
  getValues: vi.fn(),
  control: {},
  watch: vi.fn(),
  trigger: vi.fn(),
  clearErrors: vi.fn(),
  register: vi.fn(),
  handleSubmit: vi.fn(),
  setValue: vi.fn(),
  setError: vi.fn(),
  unregister: vi.fn(),
  getFieldState: vi.fn(),
  setFocus: vi.fn(),
  resetField: vi.fn(),
}

const mockSaveDatastructure = vi.fn()
let mockSelectedTab = 'basicInfo'

vi.mock('../hooks/useDatastructure', () => ({
  useDatastructure: () => ({
    areAssignmentsDirty: false,
    completedTabs: [],
    form: mockForm,
    hasFormErrors: false,
    isLoading: false,
    resetToInitialState: vi.fn(),
    saveDatastructure: mockSaveDatastructure,
    selectedTab: mockSelectedTab,
    setSelectedTab: vi.fn(),
  }),
}))

const mockEditor = {
  hasUnsavedVersions: false,
  isSavingVersions: false,
  isSaveInProgress: false,
  validateVersions: vi.fn(),
  saveAllVersions: vi.fn(),
  resetAllVersions: vi.fn(),
  activateVersionWhenListed: vi.fn(),
  savedIdOf: vi.fn(),
}

const mockUseDatastructureEditor = vi.fn((_input: { isSaveLocked: boolean }) => mockEditor)

vi.mock('../hooks/useDatastructureEditor', () => ({
  useDatastructureEditor: (input: { isSaveLocked: boolean }) => mockUseDatastructureEditor(input),
}))

vi.mock('./basic-info-tab/BasicInfoTab', () => ({
  BasicInfoTab: ({ isReadOnly }: { isReadOnly: boolean }) => (
    <div data-testid="basicInfoTab" data-readonly={isReadOnly} />
  ),
}))

let mockVersionActionsInput: { refresh: () => void } | undefined

const mockVersionActions = {
  versionToDelete: null as { datastructureId: string; versionId: string; deleteLocally?: () => void } | null,
  isInUseInfoOpen: false,
  isDeleting: false,
  requestDeletion: vi.fn(),
  deleteVersion: vi.fn(),
  cancelDeletion: vi.fn(),
  closeInUseInfo: vi.fn(),
}

vi.mock('../../hooks/useDatastructureVersionActions', () => ({
  useDatastructureVersionActions: (input: { refresh: () => void }) => {
    mockVersionActionsInput = input
    return mockVersionActions
  },
}))

interface MockDuplicationInput {
  activateVersionWhenListed: unknown
  savedIdOf: unknown
  hasUnsavedChanges: boolean
  saveAll: (afterSave: (isSaved: boolean, hasSentRequest: boolean) => void) => Promise<boolean>
  isSaving: boolean
  isRefreshing: boolean
}

const closedSaveFirstProps = { isOpen: false, isSaving: false, onCancel: vi.fn(), onConfirm: vi.fn() }

const mockDuplication = {
  requestDuplicate: vi.fn(),
  modalProps: null as { initialSourceVersionId: string } | null,
  saveFirstProps: closedSaveFirstProps,
}

const mockUseDuplicationFlow = vi.fn((_input: MockDuplicationInput) => mockDuplication)

vi.mock('../hooks/useDuplicationFlow', () => ({
  useDuplicationFlow: (input: MockDuplicationInput) => mockUseDuplicationFlow(input),
}))

vi.mock('../../components/duplicate-modal/DuplicateModal', () => ({
  DuplicateModal: () => <div data-testid="duplicateModal" />,
}))

vi.mock('./structure-definition-tab/StructureDefinition', () => ({
  StructureDefinition: ({
    canDelete,
    versionActions,
    onDuplicateVersion,
  }: {
    canDelete: boolean
    versionActions: unknown
    onDuplicateVersion?: unknown
  }) => (
    <div
      data-testid="structureDefinition"
      data-can-delete={String(canDelete)}
      data-has-version-actions={String(versionActions === mockVersionActions)}
      data-has-duplication={String(onDuplicateVersion === mockDuplication.requestDuplicate)}
    />
  ),
}))

vi.mock('./access-management-tab/AccessManagementTab', () => ({
  AccessManagementTab: () => <div data-testid="accessManagementTab" />,
}))

vi.mock('@/components/ui/form', () => ({
  Form: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/page-container/PageContainer', () => ({
  PageContainer: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

// Title and badge come from the real header; only the tabs are buttons that tests can click.
vi.mock('@/components/page-header/PageHeader', async importOriginal => {
  const { PageHeader: RealPageHeader } = await importOriginal<typeof import('@/components/page-header/PageHeader')>()
  return {
    PageHeader: ({
      title,
      badgeTitle,
      customElement,
      segmentedControlBarProps,
    }: {
      title: string
      badgeTitle?: string
      customElement: React.ReactNode
      segmentedControlBarProps?: {
        tabs: { value: string; label: string }[]
        onTabChange: (tab: string) => void
        disabledTabs?: string[]
      }
    }) => (
      <div>
        <RealPageHeader title={title} badgeTitle={badgeTitle} />
        {customElement}
        {segmentedControlBarProps && (
          <div data-testid="segmentedControlBar">
            {segmentedControlBarProps.tabs.map(tab => (
              <button
                key={tab.value}
                data-testid={`tab-${tab.value}`}
                disabled={segmentedControlBarProps.disabledTabs?.includes(tab.value)}
                onClick={() => segmentedControlBarProps.onTabChange(tab.value)}
              >
                {tab.label}
              </button>
            ))}
          </div>
        )}
      </div>
    ),
  }
})

vi.mock('@/components/page-background/PageBackground', () => ({
  PageBackground: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/loading-spinner/LoadingSpinner', () => ({
  LoadingSpinner: () => <div data-testid="loadingSpinner" />,
}))

/* eslint-disable react/boolean-prop-naming */
vi.mock('@/components/modals/exit-warning-modal/ExitWarningModal', () => ({
  ExitWarningModal: ({
    open,
    onDiscard,
    onConfirm,
  }: {
    open: boolean
    onDiscard: () => void
    onConfirm: () => void
  }) =>
    open ? (
      <div data-testid="exitWarningModal">
        <button data-testid="discardButton" onClick={onDiscard}>
          Discard
        </button>
        <button data-testid="confirmSaveButton" onClick={onConfirm}>
          Save
        </button>
      </div>
    ) : null,
}))
/* eslint-enable react/boolean-prop-naming */

const datastructure = {
  id: 'test-id',
  name: 'Test Datastructure',
  description: 'A test datastructure',
  type: 'CUSTOM' as const,
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  dataStructureVersions: [],
}

const defaultProps = {
  datastructure,
  initialAssignments: [],
}

interface MockAssignment {
  scopeType: string
  scopeId: string | null
  permissions: PermissionName[]
}

const mockCurrentUserAssignments = (assignments: MockAssignment[]) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'current',
      email: 'current@test.com',
      title: 'MR' as const,
      firstName: 'Current',
      lastName: 'User',
      assignments,
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

const mockCurrentUser = (permissions: PermissionName[]) =>
  mockCurrentUserAssignments([{ scopeType: 'DATASTRUCTURE', scopeId: 'test-id', permissions }])

describe('DatastructureOverview', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockSearchParams = new URLSearchParams()
    mockForm.formState.isDirty = false
    mockSelectedTab = 'basicInfo'
    mockEditor.hasUnsavedVersions = false
    mockEditor.isSavingVersions = false
    mockEditor.validateVersions.mockReturnValue(true)
    mockEditor.saveAllVersions.mockResolvedValue({ isSaved: true, hasSentRequest: true })
    mockVersionActions.isDeleting = false
    mockSaveDatastructure.mockResolvedValue(true)
    mockVersionActions.versionToDelete = null
    mockVersionActions.isInUseInfoOpen = false
    mockDuplication.modalProps = null
    mockDuplication.saveFirstProps = closedSaveFirstProps
    mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE, PERMISSION_NAMES.ASSIGNMENT_READ])
  })

  it('shows the type of the data structure as badge next to its name', () => {
    render(<DatastructureOverview {...defaultProps} datastructure={{ ...datastructure, type: 'STANDARD' }} />)

    expect(screen.getByTestId('pageHeaderBadge')).toHaveTextContent('type.STANDARD')
  })

  describe('Permission gating', () => {
    describe('Edit button (canUpdate)', () => {
      it('shows Edit button when user has DATASTRUCTURE_UPDATE permission', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE])
        render(<DatastructureOverview {...defaultProps} />)
        expect(screen.getByTestId('editButton')).toBeInTheDocument()
      })

      it('hides Edit button when user lacks DATASTRUCTURE_UPDATE permission', () => {
        mockCurrentUser([])
        render(<DatastructureOverview {...defaultProps} />)
        expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      })
    })

    describe('Status', () => {
      it('renders no status badge in read mode', () => {
        render(<DatastructureOverview {...defaultProps} />)
        expect(screen.queryByTestId('statusBadge')).not.toBeInTheDocument()
      })

      it('renders no status dropdown in edit mode', () => {
        mockSearchParams = new URLSearchParams('mode=edit')
        render(<DatastructureOverview {...defaultProps} />)
        expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
        expect(screen.queryByTestId('statusDropdown')).not.toBeInTheDocument()
      })

      it('shows Edit button for a datastructure with an available version without the RELEASE permission', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE])
        const withAvailableVersion = {
          ...datastructure,
          dataStructureVersions: [
            {
              id: 'version-1',
              version: '1.0.0',
              description: null,
              dataStructureVersionStatus: 'AVAILABLE' as const,
              dataStructureId: 'test-id',
              createdAt: '2024-01-01',
              modifiedAt: '2024-01-01',
            },
          ],
        }
        render(<DatastructureOverview {...defaultProps} datastructure={withAvailableVersion} />)
        expect(screen.getByTestId('editButton')).toBeInTheDocument()
      })
    })
  })

  describe('Read-only mode behavior', () => {
    it('starts in read-only mode', () => {
      render(<DatastructureOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'true')
    })

    it('switches to edit mode when Edit button is clicked', () => {
      render(<DatastructureOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('editButton'))
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
      expect(mockReplace).toHaveBeenCalledWith('/datastructures/test-id?mode=edit', { scroll: false })
    })

    it('starts in edit mode when mode=edit param is present', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatastructureOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'false')
    })

    it('stays in read-only mode when mode=edit param is present but the user lacks DATASTRUCTURE_UPDATE', () => {
      mockCurrentUser([])
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatastructureOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'true')
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
    })
  })

  describe('Versions tab', () => {
    const renderInEditMode = () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatastructureOverview {...defaultProps} />)
    }

    it('shows the editor with the version tabs', () => {
      mockSelectedTab = 'structureDefinition'
      render(<DatastructureOverview {...defaultProps} />)
      expect(screen.getByTestId('structureDefinition')).toBeInTheDocument()
    })

    it.each([
      [[PERMISSION_NAMES.DATASTRUCTURE_UPDATE, PERMISSION_NAMES.DATASTRUCTURE_DELETE], 'true'],
      [[PERMISSION_NAMES.DATASTRUCTURE_UPDATE], 'false'],
    ])('passes the delete permission and the deletion to the editor', (permissions, canDelete) => {
      mockCurrentUser(permissions)
      mockSelectedTab = 'structureDefinition'
      render(<DatastructureOverview {...defaultProps} />)

      const structureDefinition = screen.getByTestId('structureDefinition')
      expect(structureDefinition).toHaveAttribute('data-can-delete', canDelete)
      expect(structureDefinition).toHaveAttribute('data-has-version-actions', 'true')
    })

    it('keeps the editor instead of a spinner while the versions are saved', () => {
      mockSelectedTab = 'structureDefinition'
      mockEditor.isSavingVersions = true
      render(<DatastructureOverview {...defaultProps} />)
      expect(screen.getByTestId('structureDefinition')).toBeInTheDocument()
      expect(screen.queryByTestId('loadingSpinner')).not.toBeInTheDocument()
    })

    it('saves only the versions and refreshes once when only versions changed', async () => {
      mockEditor.hasUnsavedVersions = true
      renderInEditMode()

      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1))
      expect(mockSaveDatastructure).not.toHaveBeenCalled()
      expect(mockRefresh).toHaveBeenCalledTimes(1)
    })

    it('sends no request when a version cannot be saved', async () => {
      mockForm.formState.isDirty = true
      mockEditor.hasUnsavedVersions = true
      mockEditor.validateVersions.mockReturnValue(false)
      renderInEditMode()

      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => expect(mockEditor.validateVersions).toHaveBeenCalledTimes(1))
      expect(mockSaveDatastructure).not.toHaveBeenCalled()
      expect(mockEditor.saveAllVersions).not.toHaveBeenCalled()
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('saves the data structure without a refresh first and then the versions', async () => {
      mockForm.formState.isDirty = true
      renderInEditMode()

      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1))
      expect(mockSaveDatastructure).toHaveBeenCalledWith(false)
      expect(mockSaveDatastructure.mock.invocationCallOrder[0]).toBeLessThan(
        mockEditor.saveAllVersions.mock.invocationCallOrder[0],
      )
      expect(mockRefresh).toHaveBeenCalledTimes(1)
    })

    it('still saves the versions and reports a failure when the data structure cannot be saved', async () => {
      mockForm.formState.isDirty = true
      mockSaveDatastructure.mockResolvedValue(false)
      renderInEditMode()
      const saveBeforeNavigation = vi.mocked(useRegisterUnsavedChanges).mock.lastCall![1]!

      await act(async () => {
        expect(await saveBeforeNavigation()).toBe(false)
      })

      expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1)
    })

    it('saves the versions without a refresh before a navigation', async () => {
      mockEditor.hasUnsavedVersions = true
      renderInEditMode()
      const saveBeforeNavigation = vi.mocked(useRegisterUnsavedChanges).mock.lastCall![1]!

      await act(async () => {
        expect(await saveBeforeNavigation()).toBe(true)
      })

      expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1)
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('disables Save without unsaved changes', () => {
      renderInEditMode()
      expect(screen.getByTestId('confirmButton')).toBeDisabled()
    })

    it('disables Save and Exit while the versions are saved', () => {
      mockEditor.hasUnsavedVersions = true
      mockEditor.isSavingVersions = true
      renderInEditMode()
      expect(screen.getByTestId('confirmButton')).toBeDisabled()
      expect(screen.getByTestId('cancelButton')).toBeDisabled()
    })

    it('warns on Exit and on leaving the page when only versions are unsaved', () => {
      mockEditor.hasUnsavedVersions = true
      renderInEditMode()

      expect(screen.getByTestId('confirmButton')).toBeEnabled()
      expect(vi.mocked(useRegisterUnsavedChanges)).toHaveBeenLastCalledWith(true, expect.any(Function), true)
      fireEvent.click(screen.getByTestId('cancelButton'))
      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()
    })

    it('discards the version changes when leaving the edit mode without saving', () => {
      mockEditor.hasUnsavedVersions = true
      renderInEditMode()

      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('discardButton'))

      expect(mockEditor.resetAllVersions).toHaveBeenCalledTimes(1)
    })
  })

  describe('Version deletion dialogs', () => {
    it('asks before deleting a saved version', () => {
      mockVersionActions.versionToDelete = { datastructureId: 'test-id', versionId: 'v1' }
      render(<DatastructureOverview {...defaultProps} />)

      expect(screen.getByText('deleteConfirm.title')).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'actions.delete' }))
      expect(mockVersionActions.deleteVersion).toHaveBeenCalledTimes(1)
    })

    it('asks with its own texts before discarding an unsaved version', () => {
      mockVersionActions.versionToDelete = { datastructureId: 'test-id', versionId: 'new', deleteLocally: vi.fn() }
      render(<DatastructureOverview {...defaultProps} />)

      expect(screen.getByText('discardConfirm.title')).toBeInTheDocument()
      expect(screen.getByText('discardConfirm.description')).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'discardConfirm.confirm' }))
      expect(mockVersionActions.deleteVersion).toHaveBeenCalledTimes(1)
    })

    it('explains that a version in use cannot be deleted', () => {
      mockVersionActions.isInUseInfoOpen = true
      render(<DatastructureOverview {...defaultProps} />)

      expect(screen.getByText('infoModal.title')).toBeInTheDocument()
    })
  })

  describe('Duplication', () => {
    const update: MockAssignment = {
      scopeType: 'DATASTRUCTURE',
      scopeId: 'test-id',
      permissions: [PERMISSION_NAMES.DATASTRUCTURE_UPDATE],
    }
    const create: MockAssignment = {
      scopeType: 'TENANT',
      scopeId: null,
      permissions: [PERMISSION_NAMES.DATASTRUCTURE_CREATE],
    }

    it('shows the duplicate modal only while the duplication asks for it', () => {
      const { rerender } = render(<DatastructureOverview {...defaultProps} />)
      expect(screen.queryByTestId('duplicateModal')).not.toBeInTheDocument()

      mockDuplication.modalProps = { initialSourceVersionId: 'v1' }
      rerender(<DatastructureOverview {...defaultProps} />)

      expect(screen.getByTestId('duplicateModal')).toBeInTheDocument()
    })

    it('lets the duplication activate the new version and find the id of a saved new tab', () => {
      render(<DatastructureOverview {...defaultProps} />)

      expect(mockUseDuplicationFlow).toHaveBeenCalledWith(
        expect.objectContaining({
          activateVersionWhenListed: mockEditor.activateVersionWhenListed,
          savedIdOf: mockEditor.savedIdOf,
        }),
      )
    })

    it('shows the question to save first only while the duplication asks for it', () => {
      const { rerender } = render(<DatastructureOverview {...defaultProps} />)
      expect(screen.queryByTestId('saveBeforeDuplicateModal')).not.toBeInTheDocument()

      mockDuplication.saveFirstProps = { ...closedSaveFirstProps, isOpen: true }
      rerender(<DatastructureOverview {...defaultProps} />)

      expect(screen.getByTestId('saveBeforeDuplicateModal')).toBeInTheDocument()
    })

    it('tells the duplication about unsaved versions and saves the versions for it', async () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockEditor.hasUnsavedVersions = true
      render(<DatastructureOverview {...defaultProps} />)
      const input = mockUseDuplicationFlow.mock.lastCall![0]
      expect(input.hasUnsavedChanges).toBe(true)

      const afterSave = vi.fn()
      await act(async () => {
        await input.saveAll(afterSave)
      })

      expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1)
      expect(afterSave).toHaveBeenCalledWith(true, true)
    })

    it.each([
      ['update on a custom data structure', [update], 'CUSTOM', 'true'],
      ['only create on a standard data structure', [create], 'STANDARD', 'true'],
      ['only update on a standard data structure', [update], 'STANDARD', 'false'],
      ['neither update nor create', [], 'CUSTOM', 'false'],
    ] as const)('passes the duplication to the editor with %s', (_case, assignments, type, hasDuplication) => {
      mockCurrentUserAssignments([...assignments])
      mockSelectedTab = 'structureDefinition'
      render(<DatastructureOverview {...defaultProps} datastructure={{ ...datastructure, type }} />)

      expect(screen.getByTestId('structureDefinition')).toHaveAttribute('data-has-duplication', hasDuplication)
    })
  })

  describe('Save lock until the refresh has finished', () => {
    let finishRefresh = () => {}
    let setRefreshPromise: (promise: Promise<void>) => void = () => {}

    // Like the Next router: the refresh suspends inside the transition until the server answer is there.
    const RefreshTarget = () => {
      const [promise, setPromise] = useState<Promise<void> | null>(null)
      setRefreshPromise = setPromise
      if (promise) use(promise)
      return null
    }

    const renderWithRouter = () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(
        <>
          <DatastructureOverview {...defaultProps} />
          <Suspense fallback={null}>
            <RefreshTarget />
          </Suspense>
        </>,
      )
    }

    const lastEditorInput = () => mockUseDatastructureEditor.mock.lastCall![0]

    beforeEach(() => {
      mockRefresh.mockImplementation(() => {
        setRefreshPromise(new Promise<void>(resolve => (finishRefresh = resolve)))
      })
    })

    it('keeps Save, Exit and the editor locked until the refresh has finished', async () => {
      mockEditor.hasUnsavedVersions = true
      let finishSave = () => {}
      mockEditor.saveAllVersions.mockReturnValue(
        new Promise(resolve => (finishSave = () => resolve({ isSaved: true, hasSentRequest: true }))),
      )
      renderWithRouter()

      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1))
      mockUseDatastructureEditor.mockClear()
      await act(async () => finishSave())
      expect(mockRefresh).toHaveBeenCalledTimes(1)

      expect(screen.getByTestId('confirmButton')).toBeDisabled()
      expect(screen.getByTestId('cancelButton')).toBeDisabled()
      expect(screen.getByTestId('loadingSpinner')).toBeInTheDocument()
      expect(mockUseDatastructureEditor.mock.calls.some(([input]) => input.isSaveLocked)).toBe(true)

      await act(async () => finishRefresh())

      expect(screen.getByTestId('confirmButton')).toBeEnabled()
      expect(lastEditorInput().isSaveLocked).toBe(false)
    })

    it('tells the duplication that the page saves and refreshes until the refresh has finished', async () => {
      mockEditor.hasUnsavedVersions = true
      renderWithRouter()

      mockUseDuplicationFlow.mockClear()
      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => expect(mockRefresh).toHaveBeenCalledTimes(1))

      const inputs = mockUseDuplicationFlow.mock.calls.map(([input]) => input)
      expect(inputs.some(input => input.isSaving && input.isRefreshing)).toBe(true)

      await act(async () => finishRefresh())

      expect(mockUseDuplicationFlow.mock.lastCall![0]).toMatchObject({ isSaving: false, isRefreshing: false })
    })

    it('locks the other page tabs until the refresh has finished', async () => {
      mockSelectedTab = 'structureDefinition'
      mockEditor.hasUnsavedVersions = true
      renderWithRouter()

      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => expect(mockRefresh).toHaveBeenCalledTimes(1))

      expect(screen.getByTestId('tab-basicInfo')).toBeDisabled()
      expect(screen.getByTestId('tab-accessManagement')).toBeDisabled()
      expect(screen.getByTestId('tab-structureDefinition')).toBeEnabled()

      await act(async () => finishRefresh())

      expect(screen.getByTestId('tab-basicInfo')).toBeEnabled()
    })

    it('saves only once when a second save starts before the first has finished', async () => {
      mockEditor.hasUnsavedVersions = true
      mockEditor.saveAllVersions.mockReturnValue(new Promise(() => {}))
      renderWithRouter()
      const save = vi.mocked(useRegisterUnsavedChanges).mock.lastCall![1]!

      let isSecondSaved = true
      await act(async () => {
        void save()
        isSecondSaved = await save()
      })

      expect(isSecondSaved).toBe(false)
      expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1)
    })

    it('does not refresh when nothing was sent', async () => {
      mockEditor.hasUnsavedVersions = true
      mockEditor.saveAllVersions.mockResolvedValue({ isSaved: false, hasSentRequest: false })
      renderWithRouter()

      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1))
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('refreshes before a navigation only when the save failed', async () => {
      mockEditor.hasUnsavedVersions = true
      mockEditor.saveAllVersions.mockResolvedValue({ isSaved: false, hasSentRequest: true })
      renderWithRouter()
      const saveBeforeNavigation = vi.mocked(useRegisterUnsavedChanges).mock.lastCall![1]!

      await act(async () => {
        expect(await saveBeforeNavigation()).toBe(false)
      })

      expect(mockRefresh).toHaveBeenCalledTimes(1)
    })

    it('leaves the edit mode after "Save and exit" without an extra refresh', async () => {
      mockEditor.hasUnsavedVersions = true
      renderWithRouter()

      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('confirmSaveButton'))

      await waitFor(() => expect(mockReplace).toHaveBeenCalledWith('/datastructures/test-id', { scroll: false }))
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('keeps the editor locked after the exit while the navigation is pending', async () => {
      mockReplace.mockImplementationOnce(() => setRefreshPromise(new Promise<void>(() => {})))
      renderWithRouter()

      fireEvent.click(screen.getByTestId('cancelButton'))

      await waitFor(() => expect(mockReplace).toHaveBeenCalledWith('/datastructures/test-id', { scroll: false }))
      expect(screen.getByTestId('tab-accessManagement')).toBeDisabled()
      expect(mockUseDatastructureEditor.mock.calls.some(([input]) => input.isSaveLocked)).toBe(true)
    })

    it('locks Save, Exit and the editor while a version is deleted and until its refresh has finished', async () => {
      mockEditor.hasUnsavedVersions = true
      mockVersionActions.isDeleting = true
      renderWithRouter()

      expect(screen.getByTestId('confirmButton')).toBeDisabled()
      expect(screen.getByTestId('cancelButton')).toBeDisabled()
      expect(lastEditorInput().isSaveLocked).toBe(true)

      mockVersionActions.isDeleting = false
      await act(async () => mockVersionActionsInput!.refresh())
      expect(mockRefresh).toHaveBeenCalledTimes(1)
      expect(screen.getByTestId('confirmButton')).toBeDisabled()
      expect(screen.getByTestId('cancelButton')).toBeDisabled()

      await act(async () => finishRefresh())
      expect(screen.getByTestId('confirmButton')).toBeEnabled()
    })

    it('does not lock when an unsaved version is discarded', () => {
      mockEditor.hasUnsavedVersions = true
      mockVersionActions.versionToDelete = { datastructureId: 'test-id', versionId: 'new', deleteLocally: vi.fn() }
      renderWithRouter()

      fireEvent.click(screen.getByRole('button', { name: 'discardConfirm.confirm' }))

      expect(mockVersionActions.deleteVersion).toHaveBeenCalledTimes(1)
      expect(mockRefresh).not.toHaveBeenCalled()
      const [saveButton] = screen.getAllByTestId('confirmButton')
      expect(saveButton).toBeEnabled()
      expect(lastEditorInput().isSaveLocked).toBe(false)
    })
  })
})
