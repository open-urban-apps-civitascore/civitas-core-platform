import { fireEvent, render, screen, waitFor } from '@testing-library/react'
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
  saveAllVersions: vi.fn(),
  resetAllVersions: vi.fn(),
}

vi.mock('../hooks/useDatastructureEditor', () => ({
  useDatastructureEditor: () => mockEditor,
}))

vi.mock('./basic-info-tab/BasicInfoTab', () => ({
  BasicInfoTab: ({ isReadOnly }: { isReadOnly: boolean }) => (
    <div data-testid="basicInfoTab" data-readonly={isReadOnly} />
  ),
}))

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
  useDatastructureVersionActions: () => mockVersionActions,
}))

vi.mock('./structure-definition-tab/StructureDefinition', () => ({
  StructureDefinition: ({ canDelete, versionActions }: { canDelete: boolean; versionActions: unknown }) => (
    <div
      data-testid="structureDefinition"
      data-can-delete={String(canDelete)}
      data-has-version-actions={String(versionActions === mockVersionActions)}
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

vi.mock('@/components/page-header/PageHeader', () => ({
  PageHeader: ({
    customElement,
    segmentedControlBarProps,
  }: {
    customElement: React.ReactNode
    segmentedControlBarProps?: {
      tabs: { value: string; label: string }[]
      onTabChange: (tab: string) => void
    }
  }) => (
    <div>
      {customElement}
      {segmentedControlBarProps && (
        <div data-testid="segmentedControlBar">
          {segmentedControlBarProps.tabs.map(tab => (
            <button
              key={tab.value}
              data-testid={`tab-${tab.value}`}
              onClick={() => segmentedControlBarProps.onTabChange(tab.value)}
            >
              {tab.label}
            </button>
          ))}
        </div>
      )}
    </div>
  ),
}))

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
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  dataStructureVersions: [],
}

const defaultProps = {
  datastructure,
  initialAssignments: [],
}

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
          scopeType: 'DATASTRUCTURE',
          scopeId: 'test-id',
          permissions,
        },
      ],
    },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

describe('DatastructureOverview', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockSearchParams = new URLSearchParams()
    mockForm.formState.isDirty = false
    mockSelectedTab = 'basicInfo'
    mockEditor.hasUnsavedVersions = false
    mockEditor.isSavingVersions = false
    mockEditor.saveAllVersions.mockResolvedValue(true)
    mockSaveDatastructure.mockResolvedValue(true)
    mockVersionActions.versionToDelete = null
    mockVersionActions.isInUseInfoOpen = false
    mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE, PERMISSION_NAMES.ASSIGNMENT_READ])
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
              dataStructureVersionSource: 'OWN' as const,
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

      expect(await saveBeforeNavigation()).toBe(false)

      expect(mockEditor.saveAllVersions).toHaveBeenCalledTimes(1)
    })

    it('saves the versions without a refresh before a navigation', async () => {
      mockEditor.hasUnsavedVersions = true
      renderInEditMode()
      const saveBeforeNavigation = vi.mocked(useRegisterUnsavedChanges).mock.lastCall![1]!

      expect(await saveBeforeNavigation()).toBe(true)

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
})
