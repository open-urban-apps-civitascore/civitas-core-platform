import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { ComponentProps } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { exportToJsonSchema } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import { cls, diagram } from '@/test-support/datastructureFixtures'
import { AssignmentScope } from '@/types/assignments'
import { MeAssignment, PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructureVersion } from '@/types/datastructures'

import { DatastructureTab, DatastructureVersionMeta } from './DatastructureTab'
import { DatastructureTabInfo, DEFAULT_TAB_KEY } from './datastructureTabs'

const { mockUseGetDatastructureVersion } = vi.hoisted(() => ({
  mockUseGetDatastructureVersion: vi.fn(),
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
  useGetDatastructures: () => ({ data: undefined, isFetching: false }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: mockUseGetDatastructureVersion,
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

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

const metaFor = (overrides: Partial<DatastructureVersionMeta> = {}): Map<string, DatastructureVersionMeta> =>
  new Map([[DEFAULT_KEY, { name: 'Test Datastructure', version: '2', status: 'AVAILABLE', ...overrides }]])

const defaultProps: ComponentProps<typeof DatastructureTab> = {
  datasourceTitle: 'Test Datasource',
  tabs: [emptyDefaultTab],
  versionMeta: new Map(),
  isReadOnly: false,
  isDatasourceInUseByReleased: false,
  isDatasourceReleased: false,
  onSelectDatastructureVersion: vi.fn(),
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

  it('opens import modal when clicking import from platform on the default tab', () => {
    renderComponent()

    const trigger = screen.getByLabelText('Open menu')
    fireEvent.pointerDown(trigger, { button: 0, pointerType: 'mouse' })
    fireEvent.click(screen.getByText('import.fromPlatform'))

    expect(screen.getByTestId('dataModelImportModal')).toBeInTheDocument()
  })

  it('offers no import and shows the released info for a released data source', () => {
    renderComponent({ ...defaultProps, isDatasourceReleased: true })

    expect(screen.queryByLabelText('Open menu')).not.toBeInTheDocument()
    expect(screen.getByText('availableInfo')).toBeInTheDocument()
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
    expect(tabButtons[0]).toHaveAttribute('aria-label', 'Default DS')
    expect(tabButtons[1]).toHaveAttribute('aria-label', 'Other DS')
    expect(tabButtons[0]).toHaveAttribute('aria-current', 'true')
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

    fireEvent.click(screen.getByRole('button', { name: 'Other DS' }))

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

  it('shows the clicked node in the property inspector in read-only mode', async () => {
    const version: DatastructureVersion = {
      ...mockVersion,
      model: exportToJsonSchema(diagram('Model', [cls('class-1', 'Sensor', [])], [])),
    }
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: version } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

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
  ])('shows the usage of the assigned version %o', (usage, usageLabel, notice) => {
    mockUseGetDatastructureVersion.mockReturnValue({ data: { data: { ...mockVersion, ...usage } } })
    renderComponent({ ...defaultProps, tabs: [defaultTab], versionMeta: metaFor() })

    expect(within(screen.getByTestId('versionInfoSection')).getByRole('img', { name: usageLabel })).toBeInTheDocument()
    expect(screen.getByText(notice)).toBeInTheDocument()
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
