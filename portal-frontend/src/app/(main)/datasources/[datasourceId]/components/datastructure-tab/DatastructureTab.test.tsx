import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { ComponentProps, useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { exportToJsonSchema } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import { EMPTY_PAGINATION } from '@/const/connectors'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import { AssignmentScope } from '@/types/assignments'
import { MeAssignment, PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructureVersion } from '@/types/datastructures'
import { HttpApiCallForm } from '@/types/httpApiCalls'

import { DatastructureTab } from './DatastructureTab'
import { DatastructureTabInfo, DatastructureVersionMeta, DEFAULT_TAB_KEY } from './datastructureTabs'

const { mockUseGetDatastructureVersion, mockUseGetDatastructures } = vi.hoisted(() => ({
  mockUseGetDatastructureVersion: vi.fn(),
  mockUseGetDatastructures: vi.fn(),
}))

vi.mock('next-intl', () => ({
  useTranslations: () =>
    Object.assign((key: string, params?: Record<string, unknown>) => (params ? key + JSON.stringify(params) : key), {
      rich: (key: string) => key,
    }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/',
}))

vi.mock('@/hooks/use-query-params', () => ({
  useQueryParams: () => ({
    getApiRequestParams: vi.fn().mockReturnValue(new URLSearchParams()),
  }),
}))

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: mockUseGetDatastructures,
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: mockUseGetDatastructureVersion,
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const importableDatastructures = {
  data: [
    {
      id: 'ds-x',
      name: 'Picked DS',
      description: 'Importable',
      dataStructureVersions: [
        {
          id: 'v-x',
          version: '1.0',
          description: 'Importable version',
          dataStructureVersionStatus: 'AVAILABLE' as const,
          dataStructureVersionSource: null,
        },
      ],
      createdAt: '2024-01-01',
      modifiedAt: '2024-01-01',
    },
  ],
  totalElements: 1,
}

const pickImportableVersion = () => {
  fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)
  fireEvent.click(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' }))
  fireEvent.click(screen.getByTestId('confirmButton'))
}

const mockAssignments = (assignments: Partial<MeAssignment>[]) =>
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: { assignments },
  } as unknown as ReturnType<typeof useGetCurrentUser>)

const readAssignment = (scopeType: AssignmentScope, scopeId: string | null) => ({
  scopeType,
  scopeId,
  permissions: [PERMISSION_NAMES.DATASTRUCTURE_READ],
})

const DEFAULT_KEY = 'datastructure-1/version-1'

const emptyDefaultTab: DatastructureTabInfo = {
  versionKey: DEFAULT_TAB_KEY,
  datastructureId: null,
  versionId: null,
  isDefault: true,
  apiCallIndexes: [],
}

const defaultTab: DatastructureTabInfo = {
  versionKey: DEFAULT_KEY,
  datastructureId: 'datastructure-1',
  versionId: 'version-1',
  isDefault: true,
  apiCallIndexes: [],
}

const apiCallNamed = (name: string, path: string): HttpApiCallForm => ({
  name,
  method: 'GET',
  path,
  queryParameters: [],
  headers: [],
  body: '',
  pagination: EMPTY_PAGINATION,
  dataStructureVersionId: null,
})

const apiCallTab: DatastructureTabInfo = {
  versionKey: 'ds-2/v-2',
  datastructureId: 'ds-2',
  versionId: 'v-2',
  isDefault: false,
  apiCallIndexes: [0, 1],
}

const metaFor = (overrides: Partial<DatastructureVersionMeta> = {}): Map<string, DatastructureVersionMeta> =>
  new Map([[DEFAULT_KEY, { name: 'Test Datastructure', version: '2', status: 'AVAILABLE', ...overrides }]])

const defaultProps: ComponentProps<typeof DatastructureTab> = {
  datasourceTitle: 'Test Datasource',
  tabs: [emptyDefaultTab],
  versionMeta: new Map(),
  isReadOnly: false,
  isDatasourceInUseByReleased: false,
  isDatasourceReleased: false,
  onAssignVersion: vi.fn(),
  onOpenApiCall: vi.fn(),
}

const mockVersion: DatastructureVersion = {
  id: 'version-1',
  version: '2',
  description: null,
  dataStructureVersionStatus: 'AVAILABLE',
  dataStructureVersionSource: 'OWN',
  modelName: null,
  model: null,
  styles: null,
  dataStructure: { id: 'datastructure-1', name: 'Test Datastructure' },
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
}

const renderComponent = (props = defaultProps) => {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  })
  return render(
    <QueryClientProvider client={queryClient}>
      <DatastructureTab {...props} />
    </QueryClientProvider>,
  )
}

describe('DatastructureTab', () => {
  beforeEach(() => {
    mockUseGetDatastructureVersion.mockReset().mockReturnValue({ data: undefined })
    mockUseGetDatastructures.mockReset().mockReturnValue({ data: undefined, isFetching: false })
    mockAssignments([readAssignment('TENANT', null)])
  })

  it('renders DatastructureEditor', () => {
    renderComponent()
    expect(screen.getByTestId('datastructureEditor')).toBeInTheDocument()
  })

  it('shows placeholder when no datastructure version is selected', () => {
    renderComponent()
    expect(screen.getByText('noDatastructures')).toBeInTheDocument()
    expect(screen.getByText('creationSteps.step1')).toBeInTheDocument()
    expect(screen.getByText('creationSteps.step2')).toBeInTheDocument()
    expect(screen.getByText('creationSteps.step3')).toBeInTheDocument()
  })

  it('does not show import modal initially', () => {
    renderComponent()
    expect(screen.queryByTestId('dataModelImportModal')).not.toBeInTheDocument()
  })

  it('opens the import modal when clicking import on the default tab', () => {
    renderComponent()

    fireEvent.click(screen.getByRole('button', { name: 'import' }))

    expect(screen.getByTestId('dataModelImportModal')).toBeInTheDocument()
  })

  it('offers no import and shows the released info for a released data source', () => {
    renderComponent({ ...defaultProps, isDatasourceReleased: true })

    expect(screen.queryByRole('button', { name: 'import' })).not.toBeInTheDocument()
    expect(screen.getByText('availableInfo')).toBeInTheDocument()
  })

  it('removes the default tab and an API-call tab via onAssignVersion', () => {
    const onAssignVersion = vi.fn()
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    const apiTab: DatastructureTabInfo = {
      versionKey: 'ds-2/v-2',
      datastructureId: 'ds-2',
      versionId: 'v-2',
      isDefault: false,
      apiCallIndexes: [0, 1],
    }
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Default DS', version: '2', status: 'AVAILABLE' }],
      ['ds-2/v-2', { name: 'Other DS', version: '1', status: 'DRAFT' }],
    ])
    renderComponent({ ...defaultProps, tabs: [defaultTab, apiTab], versionMeta, onAssignVersion })

    fireEvent.click(screen.getByRole('button', { name: 'remove' }))
    expect(onAssignVersion).toHaveBeenCalledWith(defaultTab, null, null)

    fireEvent.click(screen.getByRole('button', { name: 'Other DS 1' }))
    fireEvent.click(screen.getByRole('button', { name: 'remove' }))
    expect(onAssignVersion).toHaveBeenCalledWith(apiTab, null, null)
  })

  it('offers no remove on the empty default tab', () => {
    renderComponent()

    expect(screen.queryByRole('button', { name: 'remove' })).not.toBeInTheDocument()
  })

  it('offers neither import nor remove for a released data source with a default version', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor(), isDatasourceReleased: true })

    expect(screen.queryByRole('button', { name: 'remove' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'import' })).not.toBeInTheDocument()
  })

  it('assigns the version picked in the import modal to the active default tab', () => {
    const onAssignVersion = vi.fn()
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    mockUseGetDatastructures.mockReturnValue({ data: importableDatastructures, isFetching: false })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor(), onAssignVersion })

    fireEvent.click(screen.getByRole('button', { name: 'import' }))
    pickImportableVersion()

    expect(onAssignVersion).toHaveBeenCalledWith(defaultTab, 'v-x', 'ds-x')
  })

  it('assigns the version picked in the import modal to the active API-call tab', () => {
    const onAssignVersion = vi.fn()
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    mockUseGetDatastructures.mockReturnValue({ data: importableDatastructures, isFetching: false })
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Default DS' }],
      ['ds-2/v-2', { name: 'Other DS' }],
    ])
    renderComponent({ ...defaultProps, tabs: [emptyDefaultTab, apiCallTab], versionMeta, onAssignVersion })

    fireEvent.click(screen.getByRole('button', { name: 'Other DS' }))
    fireEvent.click(screen.getByRole('button', { name: 'import' }))
    pickImportableVersion()

    expect(onAssignVersion).toHaveBeenCalledWith(apiCallTab, 'v-x', 'ds-x')
  })

  it('keeps the tab of the imported version open after an import on an API-call tab', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    mockUseGetDatastructures.mockReturnValue({ data: importableDatastructures, isFetching: false })
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      ['ds-2/v-2', { name: 'Other DS' }],
      ['ds-x/v-x', { name: 'Picked DS' }],
    ])
    const ImportFlow = () => {
      const [tabs, setTabs] = useState<DatastructureTabInfo[]>([emptyDefaultTab, apiCallTab])
      const moveApiCallTab = (_tab: DatastructureTabInfo, versionId: string | null, datastructureId: string | null) =>
        setTabs([
          emptyDefaultTab,
          { ...apiCallTab, versionKey: `${datastructureId}/${versionId}`, datastructureId, versionId },
        ])
      return (
        <DatastructureTab {...defaultProps} tabs={tabs} versionMeta={versionMeta} onAssignVersion={moveApiCallTab} />
      )
    }
    render(
      <QueryClientProvider client={new QueryClient()}>
        <ImportFlow />
      </QueryClientProvider>,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Other DS' }))
    fireEvent.click(screen.getByRole('button', { name: 'import' }))
    pickImportableVersion()

    expect(screen.getByRole('button', { name: 'Picked DS' })).toHaveAttribute('aria-current', 'true')
  })

  it('lists the API calls of the default tab of an HTTP data source and opens one on click', () => {
    const onOpenApiCall = vi.fn()
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({
      ...defaultProps,
      tabs: [{ ...defaultTab, apiCallIndexes: [1] }],
      versionMeta: metaFor(),
      apiCalls: [apiCallNamed('Archive', '/archive'), apiCallNamed('Forecast', '/forecast')],
      onOpenApiCall,
    })

    const usage = screen.getByTestId('datastructureUsage')
    expect(within(usage).queryByText('defaultHint')).not.toBeInTheDocument()
    expect(within(usage).getByText('usedBy{"count":1}')).toBeInTheDocument()
    fireEvent.click(within(usage).getByRole('button', { name: /Forecast/ }))
    expect(onOpenApiCall).toHaveBeenCalledWith(1)
  })

  it('lists the API calls of an API-call tab without the default hint', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    const versionMeta = new Map<string, DatastructureVersionMeta>([['ds-2/v-2', { name: 'Other DS' }]])
    renderComponent({
      ...defaultProps,
      tabs: [emptyDefaultTab, apiCallTab],
      versionMeta,
      apiCalls: [apiCallNamed('Archive', '/archive'), apiCallNamed('Forecast', '/forecast')],
    })

    fireEvent.click(screen.getByRole('button', { name: 'Other DS' }))

    const usage = screen.getByTestId('datastructureUsage')
    expect(within(usage).queryByText('defaultHint')).not.toBeInTheDocument()
    expect(within(usage).getByText('usedBy{"count":2}')).toBeInTheDocument()
    expect(within(usage).getByRole('button', { name: /Archive/ })).toBeInTheDocument()
    expect(within(usage).getByRole('button', { name: /Forecast/ })).toBeInTheDocument()
  })

  it('shows no API-call usage for a data source without API calls', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.queryByText(/usedBy/)).not.toBeInTheDocument()
    expect(screen.queryByText('defaultHint')).not.toBeInTheDocument()
  })

  it('opens the shown version of the Data structure in a new browser tab', () => {
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    fireEvent.click(screen.getByRole('button', { name: 'showDataStructure' }))

    expect(open).toHaveBeenCalledWith(expect.stringContaining('/datastructures/datastructure-1'), '_blank')
    expect(open.mock.calls[0][0]).toContain('version-1')
    open.mockRestore()
  })

  it('shows no released info for a draft data source', () => {
    renderComponent()

    expect(screen.queryByText('availableInfo')).not.toBeInTheDocument()
  })

  it('shows one tab per distinct version, default first', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    const tabs: DatastructureTabInfo[] = [
      defaultTab,
      { versionKey: 'ds-2/v-2', datastructureId: 'ds-2', versionId: 'v-2', isDefault: false, apiCallIndexes: [0] },
    ]
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Default DS', version: '2', status: 'AVAILABLE' }],
      ['ds-2/v-2', { name: 'Other DS', version: '1', status: 'DRAFT' }],
    ])
    renderComponent({ ...defaultProps, tabs, versionMeta })

    const group = screen.getByRole('group', { name: 'versionTabs' })
    const tabButtons = within(group).getAllByRole('button')
    expect(tabButtons[0]).toHaveAttribute('aria-label', 'Default DS 2')
    expect(tabButtons[1]).toHaveAttribute('aria-label', 'Other DS 1')
    expect(tabButtons[0]).toHaveAttribute('aria-current', 'true')
  })

  it('tells two versions of the same Data structure apart by their accessible name', () => {
    const tabs: DatastructureTabInfo[] = [
      defaultTab,
      {
        versionKey: 'datastructure-1/version-2',
        datastructureId: 'datastructure-1',
        versionId: 'version-2',
        isDefault: false,
        apiCallIndexes: [0],
      },
    ]
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Weather', version: '1' }],
      ['datastructure-1/version-2', { name: 'Weather', version: '2' }],
    ])
    renderComponent({ ...defaultProps, tabs, versionMeta })

    const tabButtons = within(screen.getByRole('group', { name: 'versionTabs' })).getAllByRole('button')
    expect(tabButtons[0]).toHaveAttribute('aria-label', 'Weather 1')
    expect(tabButtons[1]).toHaveAttribute('aria-label', 'Weather 2')
  })

  it('shows a loading state instead of the placeholder while the version loads', () => {
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByText('loading')).toBeInTheDocument()
    expect(screen.queryByText('noDatastructures')).not.toBeInTheDocument()
  })

  it('shows a loading state while the previous version is still the placeholder data', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: { ...mockVersion, id: 'other-version' } } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByText('loading')).toBeInTheDocument()
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()
  })

  it('offers a retry when the version fails to load', () => {
    const refetch = vi.fn()
    mockUseGetDatastructureVersion.mockReturnValue({ data: undefined, isError: true, refetch })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByText('errors.loadingError')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'activeSession.retry' }))
    expect(refetch).toHaveBeenCalled()
  })

  it('switches the active version when clicking another tab', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    const tabs: DatastructureTabInfo[] = [
      defaultTab,
      { versionKey: 'ds-2/v-2', datastructureId: 'ds-2', versionId: 'v-2', isDefault: false, apiCallIndexes: [0] },
    ]
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Default DS', version: '2', status: 'AVAILABLE' }],
      ['ds-2/v-2', { name: 'Other DS', version: '1', status: 'DRAFT' }],
    ])
    renderComponent({ ...defaultProps, tabs, versionMeta })

    fireEvent.click(screen.getByRole('button', { name: 'Other DS 1' }))

    expect(mockUseGetDatastructureVersion).toHaveBeenLastCalledWith(
      expect.objectContaining({ datastructureId: 'ds-2', versionId: 'v-2', isEnabled: true }),
    )
  })

  it('shows the information of the assigned version read-only in the left panel without a bottom bar', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    const panel = screen.getByTestId('versionInfoSection')
    expect(panel).toHaveTextContent('2')
    expect(within(panel).getByRole('textbox')).toBeDisabled()
    expect(within(panel).getByTestId('statusBadge')).toHaveTextContent(/^status.AVAILABLE$/)
    expect(screen.queryByTestId('bottomBar')).not.toBeInTheDocument()
    expect(screen.queryByTestId('datastructureVersionInfo')).not.toBeInTheDocument()
  })

  it('shows the model of the assigned version on the canvas and replaces it when another version is assigned', () => {
    const versionWith = (id: string, className: string): DatastructureVersion => ({
      ...mockVersion,
      id,
      model: exportToJsonSchema(diagram('Model', [cls(`${id}-class`, className, [])], [])),
    })
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: versionWith('version-1', 'Sensor') } })
    const { rerender } = renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })
    expect(screen.getByText('Sensor')).toBeInTheDocument()

    const otherTab: DatastructureTabInfo = {
      versionKey: 'datastructure-1/version-2',
      datastructureId: 'datastructure-1',
      versionId: 'version-2',
      isDefault: true,
      apiCallIndexes: [],
    }
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: versionWith('version-2', 'Station') } })
    rerender(
      <QueryClientProvider client={new QueryClient()}>
        <DatastructureTab {...defaultProps} tabs={[otherTab]} versionMeta={metaFor()} />
      </QueryClientProvider>,
    )

    expect(screen.getByText('Station')).toBeInTheDocument()
    expect(screen.queryByText('Sensor')).not.toBeInTheDocument()
  })

  it('starts with the properties panel and the elements collapsed', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByRole('button', { name: 'expandProperties' })).toBeInTheDocument()
    expect(screen.queryByText('noSelection')).not.toBeInTheDocument()
    expect(within(screen.getByTestId('elementsAndReferencesSection')).getByRole('button')).toHaveAttribute(
      'aria-expanded',
      'false',
    )
  })

  it('shows the clicked node in the property inspector in read-only mode', async () => {
    const version: DatastructureVersion = {
      ...mockVersion,
      model: exportToJsonSchema(diagram('Model', [cls('class-1', 'Sensor', [])], [])),
    }
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: version } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    fireEvent.click(screen.getByRole('button', { name: 'expandProperties' }))
    expect(screen.getByText('noSelection')).toBeInTheDocument()
    fireEvent.click(screen.getByText('Sensor'))

    await waitFor(() => expect(screen.queryByText('noSelection')).not.toBeInTheDocument())
  })

  it('shows no origin for an individual version in the version information', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByTestId('versionInfoSection')).toBeInTheDocument()
    expect(screen.queryByTestId('versionOrigin')).not.toBeInTheDocument()
  })

  it('shows the name of the data structure in the version information', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(screen.getByTestId('versionInfoSection')).toHaveTextContent('Test Datastructure')
  })

  it.each([
    [{ inUse: true, inUseByReleased: false }, 'inUse', 'readOnlyNotice.inUse'],
    [{ inUse: true, inUseByReleased: true }, 'inUseByReleased', 'readOnlyNotice.inUse'],
    [{}, 'notInUse', 'readOnlyNotice.available'],
  ])('shows the usage of the assigned version %o without a read-only notice', (usage, usageLabel, notice) => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: { ...mockVersion, ...usage } } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(within(screen.getByTestId('versionInfoSection')).getByRole('img', { name: usageLabel })).toBeInTheDocument()
    expect(screen.queryByText(notice)).not.toBeInTheDocument()
  })

  it('names the base structure in the toolbar on the default tab of an HTTP data source only', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: mockVersion } })
    const versionMeta = new Map<string, DatastructureVersionMeta>([
      [DEFAULT_KEY, { name: 'Default DS' }],
      ['ds-2/v-2', { name: 'Other DS' }],
    ])
    renderComponent({
      ...defaultProps,
      tabs: [defaultTab, apiCallTab],
      versionMeta,
      apiCalls: [apiCallNamed('Archive', '/archive'), apiCallNamed('Forecast', '/forecast')],
    })

    expect(within(screen.getByTestId('toolbar')).getByText('defaultHint')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Other DS' }))

    expect(screen.queryByText('defaultHint')).not.toBeInTheDocument()
  })

  it('shows "Draft" when the assigned version has no number', () => {
    mockUseGetDatastructureVersion.mockReturnValue({
      data: { data: { ...mockVersion, version: null, dataStructureVersionStatus: 'DRAFT' } },
    })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor({ version: null, status: 'DRAFT' }) })

    const panel = screen.getByTestId('versionInfoSection')
    expect(panel).toHaveTextContent('draft')
    expect(within(panel).getByTestId('statusBadge')).toHaveTextContent(/^status.DRAFT$/)
  })

  it('shows no version information while the assigned version loads or when none is assigned', () => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: undefined, isLoading: true })
    const { unmount } = renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()
    unmount()

    renderComponent()
    expect(screen.queryByTestId('versionInfoSection')).not.toBeInTheDocument()
  })
})

describe('DatastructureTab with an assigned data structure', () => {
  const assignedTab: DatastructureTabInfo = {
    versionKey: 'ds-1/v-1',
    datastructureId: 'ds-1',
    versionId: 'v-1',
    isDefault: true,
    apiCallIndexes: [],
  }
  const assignedProps = { ...defaultProps, tabs: [assignedTab], versionMeta: new Map() }

  beforeEach(() => {
    mockUseGetDatastructureVersion.mockReset().mockReturnValue({ data: undefined })
    mockUseGetDatastructures.mockReset().mockReturnValue({ data: undefined, isFetching: false })
  })

  it('shows the restricted state and does not fetch the version without read access', () => {
    mockAssignments([])
    renderComponent(assignedProps)

    // The properties panel has a title too, as a heading.
    expect(screen.getByText('title', { selector: 'p' })).toBeInTheDocument()
    expect(screen.getByText('description')).toBeInTheDocument()
    expect(screen.queryByText('noDatastructures')).not.toBeInTheDocument()
    expect(mockUseGetDatastructureVersion).toHaveBeenLastCalledWith(expect.objectContaining({ isEnabled: false }))
  })

  it('offers no link to a Data structure the user cannot read, but still lists its API calls', () => {
    mockAssignments([])
    renderComponent({
      ...assignedProps,
      apiCalls: [apiCallNamed('Forecast', '/forecast')],
      tabs: [{ ...assignedTab, apiCallIndexes: [0] }],
    })

    expect(screen.queryByRole('button', { name: 'showDataStructure' })).not.toBeInTheDocument()
    expect(
      within(screen.getByTestId('datastructureUsage')).getByRole('button', { name: /Forecast/ }),
    ).toBeInTheDocument()
  })

  it('shows the restricted state when the user can read only another data structure', () => {
    mockAssignments([readAssignment('DATASTRUCTURE', 'ds-2')])
    renderComponent(assignedProps)

    expect(screen.getByText('description')).toBeInTheDocument()
    expect(mockUseGetDatastructureVersion).toHaveBeenLastCalledWith(expect.objectContaining({ isEnabled: false }))
  })

  it('fetches the version when the user can read the assigned data structure', () => {
    mockAssignments([readAssignment('DATASTRUCTURE', 'ds-1')])
    renderComponent(assignedProps)

    expect(screen.queryByText('description')).not.toBeInTheDocument()
    expect(mockUseGetDatastructureVersion).toHaveBeenLastCalledWith(
      expect.objectContaining({ datastructureId: 'ds-1', versionId: 'v-1', isEnabled: true }),
    )
  })
})
