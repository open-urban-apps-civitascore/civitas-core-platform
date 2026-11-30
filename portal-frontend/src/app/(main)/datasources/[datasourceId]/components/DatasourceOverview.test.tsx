import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetDatastructures } from '@/app/services/api/datastructures/clientRequests'
import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { ConnectorType } from '@/types/connectors'
import { PERMISSION_NAMES, PermissionName } from '@/types/currentUser'
import { DATAPOOL_SCOPE_TYPES } from '@/types/datasources'

import { DatasourceOverview } from './DatasourceOverview'

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

vi.mock('@/app/services/api/datapools/clientRequests', () => ({
  useGetDatapools: vi.fn().mockReturnValue({ data: undefined, isLoading: false }),
}))

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: vi.fn().mockReturnValue({ data: undefined }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: vi.fn().mockReturnValue({ data: undefined }),
}))

const mockCurrentUser = (permissions: PermissionName[]) => {
  // Split permissions by scope type so filterAssignmentPermissions keeps them:
  // DATASOURCE_* stay in the DATASOURCE-scoped assignment, others go to TENANT.
  const datasourcePermissions = permissions.filter(p => p.startsWith('DATASOURCE'))
  const otherPermissions = permissions.filter(p => !p.startsWith('DATASOURCE'))

  const assignments = [
    {
      scopeType: 'DATASOURCE',
      scopeId: 'test-id',
      permissions: datasourcePermissions,
    },
    ...(otherPermissions.length > 0
      ? [{ scopeType: 'TENANT' as const, scopeId: null, permissions: otherPermissions }]
      : []),
  ]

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
  usePathname: () => '/datasources/test-id',
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const { mockUseWatch } = vi.hoisted(() => ({ mockUseWatch: vi.fn<(...args: unknown[]) => unknown>(() => undefined) }))

vi.mock('react-hook-form', async importOriginal => ({
  ...(await importOriginal<typeof import('react-hook-form')>()),
  useWatch: (...args: unknown[]) => mockUseWatch(...args),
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

const mockSubmitDatasource = vi.fn()
const mockHandleStatusChange = vi.fn()
let mockCanSetDraft = true
let mockSelectedConnectorType: ConnectorType = 'MQTT'

vi.mock('../hooks/useDatasourceForm', () => ({
  useDatasourceForm: () => ({
    form: mockForm,
    readyConnectorType: 'MQTT',
    selectedConnectorType: mockSelectedConnectorType,
    dataSourceStatus: 'DRAFT',
    hasStatusChanged: false,
    handleStatusChange: mockHandleStatusChange,
    canStage: false,
    canSetDraft: mockCanSetDraft,
    completedTabs: [],
    submitDatasource: mockSubmitDatasource,
    resetToInitialState: vi.fn(),
    isLoading: false,
    areAssignmentsDirty: false,
    areDatapoolsDirty: false,
    isFormDirty: mockForm.formState.isDirty,
  }),
}))

vi.mock('./basic-info/BasicInfoTab', () => ({
  BasicInfoTab: ({ isReadOnly }: { isReadOnly: boolean }) => (
    <div data-testid="basicInfoTab" data-readonly={isReadOnly} />
  ),
}))

vi.mock('./connector-tab/ConnectorTab', () => ({
  ConnectorTab: ({ isReadOnly, isDatasourceReleased }: { isReadOnly: boolean; isDatasourceReleased: boolean }) => (
    <div data-testid="connectorTab" data-readonly={isReadOnly} data-released={isDatasourceReleased} />
  ),
}))

vi.mock('./api-calls-tab/ApiCallsTab', () => ({
  ApiCallsTab: ({
    dataStructureName,
    dataStructureVersion,
  }: {
    dataStructureName?: string
    dataStructureVersion?: string
  }) => (
    <div
      data-testid="apiCallsTab"
      data-datastructure-name={dataStructureName}
      data-datastructure-version={dataStructureVersion}
    />
  ),
}))

vi.mock('./access-management/AccessManagementTab', () => ({
  AccessManagementTab: ({ isReadOnly }: { isReadOnly: boolean }) => (
    <div data-testid="accessManagementTab" data-readonly={isReadOnly} />
  ),
}))

vi.mock('./datastructure-tab/DatastructureTab', () => {
  const joinOverTabs = (tabs: { versionKey: string }[], valueOf: (versionKey: string) => string) => {
    const values: string[] = []
    for (const tab of tabs) values.push(valueOf(tab.versionKey))
    return values.join(',')
  }
  return {
    DatastructureTab: ({
      isReadOnly,
      isDatasourceReleased,
      tabs,
      versionMeta,
    }: {
      isReadOnly: boolean
      isDatasourceReleased: boolean
      tabs: { versionKey: string }[]
      versionMeta: Map<string, { name?: string; version?: string | null; status?: string }>
    }) => (
      <div
        data-testid="datastructureTab"
        data-readonly={isReadOnly}
        data-released={isDatasourceReleased}
        data-tab-keys={joinOverTabs(tabs, versionKey => versionKey)}
        data-tab-names={joinOverTabs(tabs, versionKey => versionMeta.get(versionKey)?.name ?? '')}
        data-tab-versions={joinOverTabs(
          tabs,
          versionKey => `${versionMeta.get(versionKey)?.version}:${versionMeta.get(versionKey)?.status}`,
        )}
      />
    ),
  }
})

vi.mock('./datapools-tab/DatapoolsTab', () => ({
  DatapoolsTab: ({ isReadOnly }: { isReadOnly: boolean }) => (
    <div data-testid="datapoolsTab" data-readonly={isReadOnly} />
  ),
}))

vi.mock('./datapools-tab/AddDatapoolModal', () => ({
  AddDatapoolModal: () => null,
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

const datasource = {
  id: 'test-id',
  name: 'Test Datasource',
  description: 'A test datasource',
  dataSourceStatus: 'DRAFT' as const,
  connector: { connectorType: 'MQTT' as const, urls: 'mqtt://localhost' },
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  dataStructureVersion: null,
  inUse: false,
  inUseByReleased: false,
  datapoolScope: { type: DATAPOOL_SCOPE_TYPES.NONE },
}

const defaultProps = {
  datasource,
  initialAssignments: [],
}

describe('DatasourceOverview', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockUseWatch.mockReturnValue(undefined)
    vi.mocked(useGetDatastructures).mockReturnValue({ data: undefined } as ReturnType<typeof useGetDatastructures>)
    vi.mocked(useGetDatastructureVersion).mockReturnValue({ data: undefined } as ReturnType<
      typeof useGetDatastructureVersion
    >)
    mockSearchParams = new URLSearchParams()
    mockCanSetDraft = true
    mockSelectedConnectorType = 'MQTT'
    mockForm.formState.isDirty = false
    mockCurrentUser([
      PERMISSION_NAMES.DATASOURCE_UPDATE,
      PERMISSION_NAMES.ASSIGNMENT_READ,
      PERMISSION_NAMES.DATASTRUCTURE_READ,
    ])
  })

  describe('Data structure tabs', () => {
    const summary = (id: string, dataStructureId: string, version: string, status: 'AVAILABLE' | 'DRAFT') => ({
      id,
      dataStructureId,
      version,
      description: null,
      dataStructureVersionStatus: status,
      dataStructureVersionSource: 'OWN' as const,
      createdAt: '2024-01-01',
      modifiedAt: '2024-01-01',
    })

    it('builds one tab per distinct version from the default and the API calls', () => {
      mockSelectedConnectorType = 'HTTP'
      mockUseWatch.mockReturnValue([{ dataStructureVersionId: 'v-2' }, { dataStructureVersionId: null }])
      vi.mocked(useGetDatastructures).mockReturnValue({
        data: {
          data: [
            { id: 'ds-1', name: 'Default DS', dataStructureVersions: [] },
            { id: 'ds-2', name: 'Other DS', dataStructureVersions: [] },
          ],
        },
      } as unknown as ReturnType<typeof useGetDatastructures>)

      const httpDatasource = {
        ...datasource,
        dataStructureVersion: summary('v-1', 'ds-1', '2', 'AVAILABLE'),
        apiCallDataStructureVersions: [
          { apiCallId: 'a-2', dataStructureVersion: summary('v-2', 'ds-2', '1', 'DRAFT') },
        ],
      }

      render(<DatasourceOverview datasource={httpDatasource} initialAssignments={[]} />)
      fireEvent.click(screen.getByTestId('tab-dataStructure'))

      const tab = screen.getByTestId('datastructureTab')
      expect(tab).toHaveAttribute('data-tab-keys', 'ds-1/v-1,ds-2/v-2')
      expect(tab).toHaveAttribute('data-tab-names', 'Default DS,Other DS')
    })

    it('labels the default tab of a non-HTTP Data source with name, version and status', () => {
      mockSelectedConnectorType = 'SQL'
      vi.mocked(useGetDatastructures).mockReturnValue({
        data: { data: [{ id: 'ds-1', name: 'Weather', dataStructureVersions: [] }] },
      } as unknown as ReturnType<typeof useGetDatastructures>)

      const sqlDatasource = { ...datasource, dataStructureVersion: summary('v-1', 'ds-1', '2', 'AVAILABLE') }
      render(<DatasourceOverview datasource={sqlDatasource} initialAssignments={[]} />)
      fireEvent.click(screen.getByTestId('tab-dataStructure'))

      expect(useGetDatastructures).toHaveBeenCalledWith(expect.objectContaining({ isEnabled: true }))
      const tab = screen.getByTestId('datastructureTab')
      expect(tab).toHaveAttribute('data-tab-names', 'Weather')
      expect(tab).toHaveAttribute('data-tab-versions', '2:AVAILABLE')
    })
  })

  describe('View/Edit mode initialization', () => {
    it('starts in read-only mode when no mode param', () => {
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
    })

    it('starts in edit mode when mode=edit param is present', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
    })

    it('stays in read-only mode when mode=edit param is present but the user lacks DATASOURCE_UPDATE', () => {
      mockCurrentUser([])
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
    })
  })

  describe('Mode transitions', () => {
    it('switches to edit mode and updates URL when edit button is clicked', () => {
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('editButton'))

      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
      expect(mockReplace).toHaveBeenCalledWith('/datasources/test-id?mode=edit', { scroll: false })
    })

    it('preserves existing search params when entering edit mode', () => {
      mockSearchParams = new URLSearchParams('page=2&search=foo')
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('editButton'))

      expect(mockReplace).toHaveBeenCalledWith(
        expect.stringMatching(/page=2.*mode=edit|mode=edit.*page=2/),
        expect.any(Object),
      )
    })

    it('exits to view mode and removes mode param when form is clean', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} />)

      fireEvent.click(screen.getByTestId('cancelButton'))

      expect(screen.getByTestId('editButton')).toBeInTheDocument()
      expect(mockReplace).toHaveBeenCalledWith('/datasources/test-id', { scroll: false })
    })

    it('shows exit warning modal when form is dirty', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockForm.formState.isDirty = true
      render(<DatasourceOverview {...defaultProps} />)

      fireEvent.click(screen.getByTestId('cancelButton'))

      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()
    })

    it('discards changes and returns to view mode via modal', async () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockForm.formState.isDirty = true
      render(<DatasourceOverview {...defaultProps} />)

      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('discardButton'))

      await waitFor(() => {
        expect(screen.getByTestId('editButton')).toBeInTheDocument()
        expect(mockReplace).toHaveBeenCalledWith('/datasources/test-id', { scroll: false })
      })
    })

    it('saves and returns to view mode via modal', async () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockForm.formState.isDirty = true
      mockSubmitDatasource.mockImplementation((cb: () => void) => cb())
      render(<DatasourceOverview {...defaultProps} />)

      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('confirmSaveButton'))

      await waitFor(() => {
        expect(mockSubmitDatasource).toHaveBeenCalled()
        expect(mockReplace).toHaveBeenCalledWith('/datasources/test-id', { scroll: false })
      })
    })
  })

  describe('Tab switching', () => {
    it('shows basicInfo tab by default', () => {
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toBeInTheDocument()
      expect(screen.queryByTestId('datastructureTab')).not.toBeInTheDocument()
    })

    it('switches to dataStructure tab when clicked', () => {
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-dataStructure'))

      expect(screen.getByTestId('datastructureTab')).toBeInTheDocument()
      expect(screen.queryByTestId('basicInfoTab')).not.toBeInTheDocument()
    })

    it('switches to connector tab when clicked', () => {
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-connector'))

      expect(screen.getByTestId('connectorTab')).toBeInTheDocument()
      expect(screen.queryByTestId('basicInfoTab')).not.toBeInTheDocument()
    })

    it('switches to datapool tab when clicked', () => {
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-datapools'))

      expect(screen.getByTestId('tab-datapools')).toBeInTheDocument()
      expect(screen.queryByTestId('basicInfoTab')).not.toBeInTheDocument()
    })

    it('switches to accessManagement tab when clicked', () => {
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-accessManagement'))

      expect(screen.getByTestId('accessManagementTab')).toBeInTheDocument()
      expect(screen.queryByTestId('basicInfoTab')).not.toBeInTheDocument()
    })

    it('passes isReadOnly to dataStructure tab', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-dataStructure'))

      expect(screen.getByTestId('datastructureTab')).toHaveAttribute('data-readonly', 'false')
    })
  })

  describe('API calls tab', () => {
    const tabOrder = () => screen.getAllByTestId(/^tab-/).map(tab => tab.dataset.testid)

    it('shows the API calls tab after the dataStructure tab for an HTTP connector', () => {
      mockSelectedConnectorType = 'HTTP'
      render(<DatasourceOverview {...defaultProps} />)

      expect(tabOrder()).toEqual([
        'tab-basicInfo',
        'tab-connector',
        'tab-dataStructure',
        'tab-apiCalls',
        'tab-datapools',
        'tab-accessManagement',
      ])
    })

    it.each(['MQTT', 'SQL'] as const)('hides the API calls tab for a %s connector', connectorType => {
      mockSelectedConnectorType = connectorType
      render(<DatasourceOverview {...defaultProps} />)

      expect(screen.queryByTestId('tab-apiCalls')).not.toBeInTheDocument()
    })

    it('switches to the API calls tab when clicked', () => {
      mockSelectedConnectorType = 'HTTP'
      render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-apiCalls'))

      expect(screen.getByTestId('apiCallsTab')).toBeInTheDocument()
    })

    it('switches to the connector tab when the connector type changes away from HTTP', () => {
      mockSelectedConnectorType = 'HTTP'
      const { rerender } = render(<DatasourceOverview {...defaultProps} />)
      fireEvent.click(screen.getByTestId('tab-apiCalls'))

      mockSelectedConnectorType = 'MQTT'
      rerender(<DatasourceOverview {...defaultProps} />)

      expect(screen.queryByTestId('apiCallsTab')).not.toBeInTheDocument()
      expect(screen.getByTestId('connectorTab')).toBeInTheDocument()
    })

    const withDatastructure = {
      ...datasource,
      dataStructureVersion: {
        id: 'version-1',
        version: '1.0.0',
        description: null,
        dataStructureVersionStatus: 'AVAILABLE' as const,
        dataStructureVersionSource: 'OWN' as const,
        createdAt: '2024-01-01',
        modifiedAt: '2024-01-01',
        dataStructureId: 'structure-1',
      },
    }

    const lastDatastructureQuery = () => vi.mocked(useGetDatastructures).mock.lastCall?.[0]

    it('loads the selected data structure for an HTTP connector', () => {
      mockSelectedConnectorType = 'HTTP'
      render(<DatasourceOverview datasource={withDatastructure} initialAssignments={[]} />)

      expect(lastDatastructureQuery()?.params?.get('id')).toBe('structure-1')
      expect(lastDatastructureQuery()?.isEnabled).toBe(true)
    })

    it.each([
      ['the loaded data structure is the selected one', 'structure-1', 'Charging Station'],
      ['the loaded data structure is a previous one', 'structure-0', undefined],
    ])('passes the data structure name when %s', (_name, loadedId, expectedName) => {
      mockSelectedConnectorType = 'HTTP'
      vi.mocked(useGetDatastructures).mockReturnValue({
        data: { data: [{ id: loadedId, name: 'Charging Station', dataStructureVersions: [] }] },
      } as unknown as ReturnType<typeof useGetDatastructures>)
      render(<DatasourceOverview datasource={withDatastructure} initialAssignments={[]} />)
      fireEvent.click(screen.getByTestId('tab-apiCalls'))

      const passedName = screen.getByTestId('apiCallsTab').getAttribute('data-datastructure-name') ?? undefined
      expect(passedName).toBe(expectedName)
    })

    it.each([
      ['the loaded version is the selected one', 'version-1', '1.0.0'],
      ['the loaded version is a previous one', 'version-0', undefined],
    ])('passes the data structure version when %s', (_name, loadedId, expectedVersion) => {
      mockSelectedConnectorType = 'HTTP'
      vi.mocked(useGetDatastructureVersion).mockReturnValue({
        data: { data: { id: loadedId, version: '1.0.0' } },
      } as unknown as ReturnType<typeof useGetDatastructureVersion>)
      render(<DatasourceOverview datasource={withDatastructure} initialAssignments={[]} />)
      fireEvent.click(screen.getByTestId('tab-apiCalls'))

      const passedVersion = screen.getByTestId('apiCallsTab').getAttribute('data-datastructure-version') ?? undefined
      expect(passedVersion).toBe(expectedVersion)
    })

    it('loads the data structure and its default version for an MQTT connector', () => {
      render(<DatasourceOverview datasource={withDatastructure} initialAssignments={[]} />)

      expect(lastDatastructureQuery()?.isEnabled).toBe(true)
      expect(vi.mocked(useGetDatastructureVersion).mock.lastCall?.[0]).toMatchObject({
        datastructureId: 'structure-1',
        versionId: 'version-1',
        isEnabled: true,
      })
    })
  })

  describe('Read-only mode behavior', () => {
    it('passes isReadOnly to tab content', () => {
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'true')
    })

    it('passes isReadOnly=false to tab content in edit mode', () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'false')
    })
  })

  describe('Permission gating', () => {
    describe('Edit button (canUpdate)', () => {
      it('shows Edit button when user has DATASOURCE_UPDATE permission', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE])
        render(<DatasourceOverview {...defaultProps} />)
        expect(screen.getByTestId('editButton')).toBeInTheDocument()
      })

      it('hides Edit button when user lacks DATASOURCE_UPDATE permission', () => {
        mockCurrentUser([])
        render(<DatasourceOverview {...defaultProps} />)
        expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      })
    })

    describe('Datastructure tab gating (DATASTRUCTURE_READ)', () => {
      it('shows dataStructure tab when user has DATASTRUCTURE_READ', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE, PERMISSION_NAMES.DATASTRUCTURE_READ])
        render(<DatasourceOverview {...defaultProps} />)
        expect(screen.getByTestId('tab-dataStructure')).toBeInTheDocument()
      })

      it('hides dataStructure tab when user lacks DATASTRUCTURE_READ', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE])
        render(<DatasourceOverview {...defaultProps} />)
        expect(screen.queryByTestId('tab-dataStructure')).not.toBeInTheDocument()
      })

      it('shows dataStructure tab when user lacks DATASTRUCTURE_READ but a data structure is assigned', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE])
        const assignedDatasource = {
          ...datasource,
          dataStructureVersion: {
            id: 'v-1',
            version: '1.0.0',
            description: null,
            dataStructureVersionStatus: 'AVAILABLE' as const,
            dataStructureVersionSource: 'OWN' as const,
            createdAt: '2024-01-01',
            modifiedAt: '2024-01-01',
            dataStructureId: 'ds-1',
          },
        }
        render(<DatasourceOverview {...defaultProps} datasource={assignedDatasource} />)
        expect(screen.getByTestId('tab-dataStructure')).toBeInTheDocument()
      })
    })

    describe('Edit button gating when AVAILABLE', () => {
      const availableDatasource = {
        ...datasource,
        dataSourceStatus: 'AVAILABLE' as const,
      }
      const availableProps = { ...defaultProps, datasource: availableDatasource }

      it('shows Edit button when AVAILABLE and user has both UPDATE and RELEASE', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE, PERMISSION_NAMES.DATASOURCE_RELEASE])
        render(<DatasourceOverview {...availableProps} />)
        expect(screen.getByTestId('editButton')).toBeInTheDocument()
      })

      it('hides Edit button when AVAILABLE and user has UPDATE but lacks RELEASE', () => {
        mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE])
        render(<DatasourceOverview {...availableProps} />)
        expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      })
    })
  })

  describe('In Use by Released', () => {
    const inUseDatasource = {
      ...datasource,
      dataSourceStatus: 'AVAILABLE' as const,
      inUse: true,
      inUseByReleased: true,
    }

    beforeEach(() => {
      mockCurrentUser([PERMISSION_NAMES.DATASOURCE_UPDATE, PERMISSION_NAMES.DATASOURCE_RELEASE])
    })

    it('shows the indicator only when a released entity references the data source', () => {
      render(<DatasourceOverview {...defaultProps} datasource={inUseDatasource} />)
      expect(screen.getByTestId('inUseIndicator')).toBeInTheDocument()
    })

    it('hides the indicator when only a draft entity references the data source', () => {
      render(<DatasourceOverview {...defaultProps} datasource={{ ...inUseDatasource, inUseByReleased: false }} />)
      expect(screen.queryByTestId('inUseIndicator')).not.toBeInTheDocument()
    })

    const selectDraft = async () => {
      const user = userEvent.setup()
      await user.click(screen.getByTestId('statusDropdown'))
      await user.click(await screen.findByTestId('statusOption-draft'))
    }

    it('refuses the Draft selection and explains why', async () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockCanSetDraft = false
      render(<DatasourceOverview {...defaultProps} datasource={inUseDatasource} />)

      await selectDraft()

      expect(await screen.findByTestId('infoModal')).toBeInTheDocument()
      expect(mockHandleStatusChange).not.toHaveBeenCalled()
    })

    it('applies the Draft selection when no released entity references the data source', async () => {
      mockSearchParams = new URLSearchParams('mode=edit')
      render(<DatasourceOverview {...defaultProps} datasource={{ ...inUseDatasource, inUseByReleased: false }} />)

      await selectDraft()

      expect(screen.queryByTestId('infoModal')).not.toBeInTheDocument()
      expect(mockHandleStatusChange).toHaveBeenCalledWith('DRAFT')
    })
  })

  describe('Released data source', () => {
    const availableProps = { ...defaultProps, datasource: { ...datasource, dataSourceStatus: 'AVAILABLE' as const } }

    beforeEach(() => {
      mockSearchParams = new URLSearchParams('mode=edit')
      mockCurrentUser([
        PERMISSION_NAMES.DATASOURCE_UPDATE,
        PERMISSION_NAMES.DATASOURCE_RELEASE,
        PERMISSION_NAMES.DATASTRUCTURE_READ,
      ])
    })

    it('locks the connector and data structure tabs when AVAILABLE', () => {
      render(<DatasourceOverview {...availableProps} />)

      fireEvent.click(screen.getByTestId('tab-connector'))
      expect(screen.getByTestId('connectorTab')).toHaveAttribute('data-released', 'true')

      fireEvent.click(screen.getByTestId('tab-dataStructure'))
      expect(screen.getByTestId('datastructureTab')).toHaveAttribute('data-released', 'true')
    })

    it('keeps the basic info editable when AVAILABLE', () => {
      render(<DatasourceOverview {...availableProps} />)
      expect(screen.getByTestId('basicInfoTab')).toHaveAttribute('data-readonly', 'false')
    })

    it('leaves the connector and data structure tabs unlocked when DRAFT', () => {
      render(<DatasourceOverview {...defaultProps} />)

      fireEvent.click(screen.getByTestId('tab-connector'))
      expect(screen.getByTestId('connectorTab')).toHaveAttribute('data-released', 'false')

      fireEvent.click(screen.getByTestId('tab-dataStructure'))
      expect(screen.getByTestId('datastructureTab')).toHaveAttribute('data-released', 'false')
    })
  })
})
