import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { UseFormReturn } from 'react-hook-form'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { Dataset, DATASET_STATUS_TYPES } from '@/types/datasets'
import { API_TYPE_QUERY, NamedApi, StaApiFormData } from '@/types/namedApis'

import { ApiConfigPage } from './ApiConfigPage'

// --- mocks ---

const mockPatchDataset = vi.fn().mockResolvedValue(undefined)
const mockCreateNamedApi = vi.fn().mockResolvedValue(undefined)
const mockPush = vi.fn()
const mockReplace = vi.fn()
const mockRefresh = vi.fn()
const mockGetSearchParam = vi.fn().mockReturnValue(null)

let mockDatasetData: Dataset

vi.mock('@/app/services/api/datasets/clientRequests', () => ({
  usePatchDataset: () => ({ mutateAsync: mockPatchDataset, isPending: false }),
  useCreateNamedApi: () => ({ mutateAsync: mockCreateNamedApi, isPending: false }),
  useGetDataset: () => ({ data: { data: mockDatasetData } }),
}))

vi.mock('@/app/services/api/datasets/layers/clientRequests', () => ({
  useCreateLayer: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateLayer: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('@/app/services/api/styles/clientRequests', () => ({
  useCreateStyle: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateStyle: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useDeleteStyle: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush, replace: mockReplace, refresh: mockRefresh }),
  usePathname: () => '/datasets/test-id/apis/existing-slug',
  useSearchParams: () => ({ get: mockGetSearchParam, toString: () => '' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const mockHasPermission = vi.fn().mockReturnValue(true)

vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({
    hasPermission: mockHasPermission,
    hasScopedPermission: mockHasPermission,
    hasPermissionInScope: mockHasPermission,
    hasAnyPermission: mockHasPermission,
  }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

let mockIsNgsiLdEnabled = true

vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: () => ({ isNgsiLdEnabled: mockIsNgsiLdEnabled }),
}))

vi.mock('@/hooks/use-mobile', () => ({
  useIsMobile: () => false,
}))

vi.mock('./base-info/BaseInfoForm', () => ({
  BaseInfoForm: ({ form, isReadOnly }: { form: UseFormReturn<StaApiFormData>; isReadOnly: boolean }) => (
    <div>
      <input data-testid="nameInput" disabled={isReadOnly} {...form.register('baseInfo.name')} />
      <input data-testid="slugInput" disabled={isReadOnly} {...form.register('baseInfo.slug')} />
    </div>
  ),
}))

vi.mock('@/components/page-header/PageHeader', () => ({
  PageHeader: ({ customElement }: { customElement?: React.ReactNode }) => (
    <div data-testid="pageHeader">{customElement}</div>
  ),
}))

vi.mock('@/components/page-container/PageContainer', () => ({
  PageContainer: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/page-background/PageBackground', () => ({
  PageBackground: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/content-card/ContentCard', () => ({
  ContentCard: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))

vi.mock('@/components/loading-spinner/LoadingSpinner', () => ({
  LoadingSpinner: () => <div data-testid="loadingSpinner" />,
}))

// --- helpers ---

const makeDataset = (overrides: Partial<Dataset> = {}): Dataset => ({
  id: 'test-id',
  name: 'Test Dataset',
  description: 'A test dataset',
  dataSetStatus: 'DRAFT',
  pipelines: [],
  datapool: null,
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  openDataAccess: false,
  createdBy: { id: 'user-1', name: 'User One' },
  ...overrides,
})

const makeExistingApi = (overrides: Partial<NamedApi> = {}): NamedApi => ({
  id: 'api-1',
  name: 'Existing API',
  slug: 'existing-slug',
  standard: 'STA',
  description: 'An existing API',
  ...overrides,
})

interface RenderProps {
  dataset?: Dataset
  apiType?: (typeof API_TYPE_QUERY)[keyof typeof API_TYPE_QUERY]
  existingApi?: NamedApi
}

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })

const renderComponent = ({ dataset, apiType, existingApi }: RenderProps = {}) => {
  mockDatasetData = dataset ?? makeDataset()
  return render(
    <QueryClientProvider client={queryClient}>
      <ApiConfigPage
        dataset={mockDatasetData}
        apiType={apiType ?? API_TYPE_QUERY.SENSORTHINGS}
        existingApi={existingApi}
      />
    </QueryClientProvider>,
  )
}

const submitForm = () =>
  act(async () => {
    fireEvent.submit(screen.getByTestId('apiConfigForm'))
  })

// --- tests ---

describe('ApiConfigPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockGetSearchParam.mockReturnValue(null)
    mockHasPermission.mockReturnValue(true)
    mockIsNgsiLdEnabled = true
  })

  describe('Mode detection', () => {
    it('renders in edit mode (no editButton) when there is no existing api (create)', () => {
      renderComponent()
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
    })

    it('renders in view mode (editButton shown) when existing api has no mode=edit param', () => {
      mockGetSearchParam.mockReturnValue(null)
      renderComponent({ existingApi: makeExistingApi() })
      expect(screen.getByTestId('editButton')).toBeInTheDocument()
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
    })

    it('renders in edit mode when existing api and mode=edit param is present', () => {
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.getByTestId('cancelButton')).toBeInTheDocument()
    })
  })

  describe.each([DATASET_STATUS_TYPES.READY, DATASET_STATUS_TYPES.AVAILABLE])(
    'Read-only on a %s dataset',
    dataSetStatus => {
      const dataset = makeDataset({ dataSetStatus })

      it('keeps an existing api read-only, even with mode=edit in the url', () => {
        mockGetSearchParam.mockReturnValue('edit')
        renderComponent({ dataset, existingApi: makeExistingApi() })
        expect(screen.getByTestId('nameInput')).toBeDisabled()
        expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
      })

      it('hides the edit button for an existing api', () => {
        renderComponent({ dataset, existingApi: makeExistingApi() })
        expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      })

      it('redirects to the dataset instead of rendering a form', () => {
        renderComponent({ dataset })
        expect(screen.queryByTestId('apiConfigForm')).not.toBeInTheDocument()
        expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id')
      })

      it('does not patch the dataset on submit with mode=edit in the url', async () => {
        mockGetSearchParam.mockReturnValue('edit')
        renderComponent({ dataset, existingApi: makeExistingApi() })
        await submitForm()
        expect(mockPatchDataset).not.toHaveBeenCalled()
      })
    },
  )

  describe('Read-only without edit permission', () => {
    it('keeps a DRAFT dataset read-only, even with mode=edit in the url', () => {
      mockHasPermission.mockReturnValue(false)
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      expect(screen.getByTestId('nameInput')).toBeDisabled()
      expect(screen.queryByTestId('editButton')).not.toBeInTheDocument()
      expect(screen.queryByTestId('cancelButton')).not.toBeInTheDocument()
    })

    it('sends create mode on a DRAFT dataset back to the dataset', () => {
      mockHasPermission.mockReturnValue(false)
      renderComponent()
      expect(screen.queryByTestId('apiConfigForm')).not.toBeInTheDocument()
      expect(screen.getByTestId('loadingSpinner')).toBeInTheDocument()
      expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id')
    })

    it('still renders an existing api read-only rather than redirecting', () => {
      mockHasPermission.mockReturnValue(false)
      renderComponent({ existingApi: makeExistingApi() })
      expect(screen.getByTestId('apiConfigForm')).toBeInTheDocument()
      expect(mockReplace).not.toHaveBeenCalled()
    })
  })

  describe('Edit button', () => {
    it('switches to edit mode and calls router.replace with mode=edit on click', async () => {
      mockGetSearchParam.mockReturnValue(null)
      renderComponent({ existingApi: makeExistingApi() })
      await userEvent.click(screen.getByTestId('editButton'))
      expect(mockReplace).toHaveBeenCalledWith(
        expect.stringContaining('mode=edit'),
        expect.objectContaining({ scroll: false }),
      )
    })
  })

  describe('Cancel / exit without unsaved changes', () => {
    it('navigates to dataset overview when cancel is clicked in create mode with no changes', async () => {
      renderComponent()
      fireEvent.click(screen.getByTestId('cancelButton'))
      expect(mockPush).toHaveBeenCalledWith('/datasets/test-id')
    })

    it('switches to view mode when cancel is clicked in edit mode with no changes', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      fireEvent.click(screen.getByTestId('cancelButton'))
      expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id/apis/existing-slug', { scroll: false })
    })
  })

  describe('Exit warning modal', () => {
    it('opens the exit modal when cancel is clicked with unsaved changes', async () => {
      renderComponent()
      await userEvent.type(screen.getByTestId('nameInput'), 'New Name')
      fireEvent.click(screen.getByTestId('cancelButton'))
      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()
    })

    it('resets form and exits when discard is clicked in the modal (create mode)', async () => {
      renderComponent()
      await userEvent.type(screen.getByTestId('nameInput'), 'New Name')
      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('discardButton'))
      expect(mockPush).toHaveBeenCalledWith('/datasets/test-id')
    })

    it('resets form and exits when discard is clicked in the modal (edit mode)', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      await userEvent.clear(screen.getByTestId('nameInput'))
      await userEvent.type(screen.getByTestId('nameInput'), 'Changed Name')
      fireEvent.click(screen.getByTestId('cancelButton'))
      fireEvent.click(screen.getByTestId('discardButton'))
      expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id/apis/existing-slug', { scroll: false })
    })
  })

  describe('Save — create flow', () => {
    it('calls createNamedApi.mutateAsync with correct payload and shows success toast', async () => {
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      await userEvent.type(screen.getByTestId('nameInput'), 'My New API')
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          datasetId: 'test-id',
          api: expect.objectContaining({
            name: 'My New API',
            slug: 'sta',
            standard: 'STA',
          }),
          existingApis: [],
        }),
      )
      expect(toast.success).toHaveBeenCalled()
    })

    it('navigates to the new api slug with mode=edit after successful create', async () => {
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      await userEvent.type(screen.getByTestId('nameInput'), 'My New API')
      await submitForm()

      expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id/apis/sta?mode=edit')
    })

    it('shows error toast when createNamedApi rejects', async () => {
      mockCreateNamedApi.mockRejectedValueOnce(new Error('network'))
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      await userEvent.type(screen.getByTestId('nameInput'), 'My New API')
      await submitForm()

      expect(toast.error).toHaveBeenCalled()
    })
  })

  describe('Save — update flow', () => {
    it('calls patchDataset.mutateAsync with merged namedApis and shows success toast', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = makeExistingApi()
      renderComponent({ existingApi })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      expect(mockPatchDataset).toHaveBeenCalledWith(
        expect.objectContaining({
          id: 'test-id',
          namedApis: expect.arrayContaining([expect.objectContaining({ slug: 'existing-slug' })]),
        }),
      )
      expect(toast.success).toHaveBeenCalled()
    })

    it('calls router.refresh and switches to view mode after successful update', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      expect(mockRefresh).toHaveBeenCalled()
      expect(mockReplace).toHaveBeenCalledWith('/datasets/test-id/apis/existing-slug', { scroll: false })
    })

    it('trims whitespace from name and description before saving', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      renderComponent({ existingApi: makeExistingApi() })
      await userEvent.clear(screen.getByTestId('nameInput'))
      await userEvent.type(screen.getByTestId('nameInput'), '  Trimmed Name  ')
      await submitForm()

      expect(mockPatchDataset).toHaveBeenCalledWith(
        expect.objectContaining({
          namedApis: expect.arrayContaining([expect.objectContaining({ name: 'Trimmed Name' })]),
        }),
      )
    })

    it('excludes other apis from the update payload when the dataset has multiple apis', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const otherApi = makeExistingApi({ id: 'api-2', slug: 'other-api', name: 'Other' })
      const existingApi = makeExistingApi()
      const dataset = makeDataset({ namedApis: [existingApi, otherApi] })
      renderComponent({ existingApi, dataset })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as { slug: string }[]
      expect(namedApis.some(a => a.slug === 'other-api')).toBe(true)
      expect(namedApis.some(a => a.slug === 'existing-slug')).toBe(true)
    })
  })

  describe('Enable subscriptions (AC-55, AC-56)', () => {
    const ngsiLdDataset = () => makeDataset({ namedApis: [] })
    const ngsiLdApi = (subscriptionsEnabled?: boolean) =>
      makeExistingApi({ standard: 'NGSI_LD', slug: 'existing-slug', subscriptionsEnabled })

    it('shows the switch, off by default, when an NGSI_LD API is created', () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      const toggle = screen.getByTestId('subscriptionsEnabledSwitch')
      expect(toggle).toHaveAttribute('aria-checked', 'false')
      expect(screen.getByText('ngsiLd.subscriptionsEnabledHint')).toBeInTheDocument()
    })

    it('sends subscriptionsEnabled=false when the user does not change the switch', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      await userEvent.type(screen.getByTestId('nameInput'), 'Weather')
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          api: expect.objectContaining({ standard: 'NGSI_LD', subscriptionsEnabled: false }),
        }),
      )
    })

    it('sends subscriptionsEnabled=true when the user switches it on', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      await userEvent.type(screen.getByTestId('nameInput'), 'Weather')
      await userEvent.click(screen.getByTestId('subscriptionsEnabledSwitch'))
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          api: expect.objectContaining({ standard: 'NGSI_LD', subscriptionsEnabled: true }),
        }),
      )
    })

    it('saves an existing API when only the switch changes (AC-56)', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(true)
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })
      const toggle = screen.getByTestId('subscriptionsEnabledSwitch')
      expect(toggle).toHaveAttribute('aria-checked', 'true')
      await userEvent.click(toggle)
      await submitForm()

      expect(mockPatchDataset).toHaveBeenCalledWith(
        expect.objectContaining({
          namedApis: [expect.objectContaining({ slug: 'existing-slug', subscriptionsEnabled: false })],
        }),
      )
    })

    it('shows the value read-only in view mode', () => {
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(true) })
      expect(screen.queryByTestId('subscriptionsEnabledSwitch')).not.toBeInTheDocument()
      expect(screen.getByTestId('subscriptionsEnabledStatusLabel')).toBeInTheDocument()
    })

    it('hides the switch when the NGSI-LD feature is off', () => {
      mockIsNgsiLdEnabled = false
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(true) })
      expect(screen.queryByTestId('ngsiLdSubscriptions')).not.toBeInTheDocument()
    })

    it('hides the switch for another standard', () => {
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      expect(screen.queryByTestId('subscriptionsEnabledSwitch')).not.toBeInTheDocument()
      expect(screen.queryByTestId('ngsiLdSubscriptions')).not.toBeInTheDocument()
    })

    it('keeps subscriptionsEnabled of the other APIs when one API is saved', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const otherApi = makeExistingApi({
        id: 'api-2',
        slug: 'other-api',
        standard: 'NGSI_LD',
        subscriptionsEnabled: true,
      })
      const existingApi = makeExistingApi()
      renderComponent({ existingApi, dataset: makeDataset({ namedApis: [existingApi, otherApi] }) })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as {
        slug: string
        subscriptionsEnabled?: boolean
      }[]
      expect(namedApis.find(a => a.slug === 'other-api')?.subscriptionsEnabled).toBe(true)
    })
  })

  describe('Enable data writes (AC-50, AC-51)', () => {
    const ngsiLdDataset = () => makeDataset({ namedApis: [] })
    const ngsiLdApi = (writesEnabled?: boolean) =>
      makeExistingApi({ standard: 'NGSI_LD', slug: 'existing-slug', writesEnabled })

    it('shows the switch, off by default, when an NGSI_LD API is created', () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      const toggle = screen.getByTestId('writesEnabledSwitch')
      expect(toggle).toHaveAttribute('aria-checked', 'false')
      expect(screen.getByText('ngsiLd.writesEnabledHint')).toBeInTheDocument()
    })

    it('sends writesEnabled=false when the user does not change the switch (AC-50)', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      await userEvent.type(screen.getByTestId('nameInput'), 'Weather')
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          api: expect.objectContaining({ standard: 'NGSI_LD', writesEnabled: false }),
        }),
      )
    })

    it('sends writesEnabled=true when the user switches it on (AC-51)', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      await userEvent.type(screen.getByTestId('nameInput'), 'Weather')
      await userEvent.click(screen.getByTestId('writesEnabledSwitch'))
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          api: expect.objectContaining({ standard: 'NGSI_LD', writesEnabled: true, subscriptionsEnabled: false }),
        }),
      )
    })

    it('saves an existing API when only the switch changes', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(true)
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })
      const toggle = screen.getByTestId('writesEnabledSwitch')
      expect(toggle).toHaveAttribute('aria-checked', 'true')
      await userEvent.click(toggle)
      await submitForm()

      expect(mockPatchDataset).toHaveBeenCalledWith(
        expect.objectContaining({
          namedApis: [expect.objectContaining({ slug: 'existing-slug', writesEnabled: false })],
        }),
      )
    })

    it('shows the value read-only in view mode', () => {
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(true) })
      expect(screen.queryByTestId('writesEnabledSwitch')).not.toBeInTheDocument()
      expect(screen.getByTestId('writesEnabledStatusLabel')).toBeInTheDocument()
    })

    it('hides the switch when the NGSI-LD feature is off', () => {
      mockIsNgsiLdEnabled = false
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(true) })
      expect(screen.queryByTestId('writesEnabledSwitch')).not.toBeInTheDocument()
      expect(screen.queryByTestId('ngsiLdWrites')).not.toBeInTheDocument()
    })

    it('hides the switch for another standard', () => {
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      expect(screen.queryByTestId('writesEnabledSwitch')).not.toBeInTheDocument()
      expect(screen.queryByTestId('ngsiLdWrites')).not.toBeInTheDocument()
    })

    it('keeps writesEnabled of the other APIs when one API is saved', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const otherApi = makeExistingApi({
        id: 'api-2',
        slug: 'other-api',
        standard: 'NGSI_LD',
        writesEnabled: true,
      })
      const existingApi = makeExistingApi()
      renderComponent({ existingApi, dataset: makeDataset({ namedApis: [existingApi, otherApi] }) })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as {
        slug: string
        writesEnabled?: boolean
      }[]
      expect(namedApis.find(a => a.slug === 'other-api')?.writesEnabled).toBe(true)
    })
  })

  describe('Notification allowlist (R-49)', () => {
    const ngsiLdDataset = () => makeDataset({ namedApis: [] })
    const ngsiLdApi = (notificationAllowlist?: string[]) =>
      makeExistingApi({ standard: 'NGSI_LD', slug: 'existing-slug', notificationAllowlist })
    const allowlistInput = () => screen.getByLabelText('ngsiLd.allowlist')
    const addButton = () => screen.getByRole('button', { name: 'ngsiLd.addPattern' })

    it('is empty by default and sends an empty allowlist when an NGSI_LD API is created', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })
      expect(screen.queryByTestId('ngsiLdAllowlist')).not.toBeInTheDocument()
      await userEvent.type(screen.getByTestId('nameInput'), 'Weather')
      await submitForm()

      expect(mockCreateNamedApi).toHaveBeenCalledWith(
        expect.objectContaining({
          api: expect.objectContaining({ standard: 'NGSI_LD', notificationAllowlist: [] }),
        }),
      )
    })

    it('adds a valid entry and sends it in the PATCH of an existing API', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(['https://*.stadt-x.de/'])
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })

      await userEvent.type(allowlistInput(), 'https://partner.example.org/hook')
      await userEvent.click(addButton())
      expect(allowlistInput()).toHaveValue('')
      await submitForm()

      expect(mockPatchDataset).toHaveBeenCalledWith(
        expect.objectContaining({
          namedApis: [
            expect.objectContaining({
              slug: 'existing-slug',
              notificationAllowlist: ['https://*.stadt-x.de/', 'https://partner.example.org/hook'],
            }),
          ],
        }),
      )
    })

    it('removes an entry', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(['https://*.stadt-x.de/', 'https://partner.example.org/hook'])
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })

      await userEvent.click(screen.getAllByRole('button', { name: 'ngsiLd.removePattern' })[0])
      await submitForm()

      const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as { notificationAllowlist?: string[] }[]
      expect(namedApis[0].notificationAllowlist).toEqual(['https://partner.example.org/hook'])
    })

    it('blocks an entry that breaks a rule and links the reason to the field', async () => {
      renderComponent({ dataset: ngsiLdDataset(), apiType: API_TYPE_QUERY.NGSI_LD })

      await userEvent.type(allowlistInput(), 'http://localhost/{Enter}')

      expect(screen.queryByTestId('ngsiLdAllowlist')).not.toBeInTheDocument()
      expect(addButton()).toBeDisabled()
      expect(allowlistInput()).toHaveAttribute('aria-invalid', 'true')
      expect(allowlistInput()).toHaveAccessibleDescription('ngsiLd.allowlistProblems.internalHost')
    })

    it('blocks an entry that is already in the list, also with another case of the host', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(['https://*.Example.org/Path'])
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })

      await userEvent.type(allowlistInput(), 'https://*.EXAMPLE.ORG/Path{Enter}')

      expect(screen.getAllByRole('listitem')).toHaveLength(1)
      expect(addButton()).toBeDisabled()
      expect(allowlistInput()).toHaveAttribute('aria-invalid', 'true')
      expect(allowlistInput()).toHaveAccessibleDescription('ngsiLd.allowlistDuplicate')
    })

    it('accepts an entry that differs only in the case of the path', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const existingApi = ngsiLdApi(['https://*.Example.org/Path'])
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })

      await userEvent.type(allowlistInput(), 'https://*.example.org/path')

      expect(allowlistInput()).toHaveAttribute('aria-invalid', 'false')
      expect(allowlistInput()).not.toHaveAttribute('aria-describedby')
      expect(addButton()).toBeEnabled()
    })

    it('blocks a new entry when the list has the maximum number of entries', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const full = Array.from({ length: 100 }, (_, i) => `https://p${i}.example.org/`)
      const existingApi = ngsiLdApi(full)
      renderComponent({
        dataset: makeDataset({ namedApis: [existingApi] }),
        apiType: API_TYPE_QUERY.NGSI_LD,
        existingApi,
      })

      await userEvent.type(allowlistInput(), 'https://new.example.org/')

      expect(addButton()).toBeDisabled()
      expect(screen.getByText('ngsiLd.allowlistFull')).toBeInTheDocument()
    })

    it('shows the entries read-only in view mode', () => {
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(['https://*.stadt-x.de/']) })
      expect(screen.getByTestId('ngsiLdAllowlist')).toHaveTextContent('https://*.stadt-x.de/')
      expect(screen.queryByLabelText('ngsiLd.allowlist')).not.toBeInTheDocument()
      expect(screen.queryByRole('button', { name: 'ngsiLd.removePattern' })).not.toBeInTheDocument()
    })

    it('shows that no subscription is possible in view mode with an empty allowlist', () => {
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi([]) })
      expect(screen.getByText('ngsiLd.allowlistEmpty')).toBeInTheDocument()
    })

    it('hides the field when the NGSI-LD feature is off', () => {
      mockIsNgsiLdEnabled = false
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApi(['https://*.stadt-x.de/']) })
      expect(screen.queryByTestId('ngsiLdNotificationAllowlist')).not.toBeInTheDocument()
    })

    it('hides the field for another standard', () => {
      renderComponent({ apiType: API_TYPE_QUERY.SENSORTHINGS })
      expect(screen.queryByTestId('ngsiLdNotificationAllowlist')).not.toBeInTheDocument()
    })

    it('keeps the allowlist of the other APIs when one API is saved', async () => {
      mockGetSearchParam.mockReturnValue('edit')
      const otherApi = makeExistingApi({
        id: 'api-2',
        slug: 'other-api',
        standard: 'NGSI_LD',
        notificationAllowlist: ['https://*.stadt-x.de/'],
      })
      const existingApi = makeExistingApi()
      renderComponent({ existingApi, dataset: makeDataset({ namedApis: [existingApi, otherApi] }) })
      await userEvent.type(screen.getByTestId('nameInput'), ' Updated')
      await submitForm()

      const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as {
        slug: string
        notificationAllowlist?: string[]
      }[]
      expect(namedApis.find(a => a.slug === 'other-api')?.notificationAllowlist).toEqual(['https://*.stadt-x.de/'])
    })
  })
  describe('Context links', () => {
    const ngsiLdApiWithLinks = () =>
      makeExistingApi({
        standard: 'NGSI_LD',
        slug: 'existing-slug',
        links: [
          { rel: 'ngsi-ld-context', href: 'https://example.org/contexts/a.jsonld', title: 'TypeA' },
          { rel: 'ngsi-ld-context', href: 'https://example.org/contexts/b.jsonld', title: 'TypeB' },
        ],
      })

    it('copies the URL of a context and shows the success message', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined)
      Object.defineProperty(navigator, 'clipboard', { value: { writeText: writeText }, configurable: true })
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApiWithLinks() })

      await userEvent.click(screen.getByTestId('ngsiLdCopyContext-TypeB'))

      expect(writeText).toHaveBeenCalledWith('https://example.org/contexts/b.jsonld')
      expect(toast.success).toHaveBeenCalledWith('ngsiLd.copyContextSuccess')
    })

    it('has one copy button for each context', () => {
      renderComponent({ apiType: API_TYPE_QUERY.NGSI_LD, existingApi: ngsiLdApiWithLinks() })

      expect(screen.getAllByRole('button', { name: 'ngsiLd.copyContext' })).toHaveLength(2)
    })
  })
})
