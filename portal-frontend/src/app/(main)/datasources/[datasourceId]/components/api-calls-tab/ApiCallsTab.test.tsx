import { zodResolver } from '@hookform/resolvers/zod'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { Path, useForm, UseFormReturn, useFormState } from 'react-hook-form'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { apiRequest } from '@/app/services/api/request/apiRequest'
import {
  DISABLED_CHECKBOX_CLASS_NAME,
  DISABLED_INPUT_CLASS_NAME,
} from '@/components/form/fields/disabledFieldClassNames'
import { Form } from '@/components/ui/form'
import {
  EMPTY_CURSOR_PAGINATION,
  EMPTY_LIMIT_OFFSET_PAGINATION,
  EMPTY_NEXT_LINK_PAGINATION,
  EMPTY_PAGINATION,
  MAX_HTTP_BODY_LENGTH,
} from '@/const/connectors'
import {
  CURSOR_PAGINATION_FORM,
  LIMIT_OFFSET_PAGINATION_FORM,
  NEXT_LINK_PAGINATION_FORM,
  PAGINATION_FORM,
} from '@/test-support/paginationFixtures'
import { HttpAuthenticationForm } from '@/types/connectors'
import { DatasourceFormDraft, DatasourceFormDraftSchema } from '@/types/datasources'
import { ApiCallSnapshots, CollapsedApiCallSections, HttpApiCallForm } from '@/types/httpApiCalls'

import { ApiCallsTab } from './ApiCallsTab'

vi.mock('next-intl', () => ({
  useTranslations: () =>
    Object.assign((key: string, values?: { name?: string }) => (values?.name ? `${key}:${values.name}` : key), {
      has: () => true,
    }),
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

const mockApiRequest = vi.mocked(apiRequest)

vi.mock('sonner', () => ({
  toast: { success: vi.fn() },
}))

vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({ hasPermission: () => true, hasScopedPermission: () => true }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: ({ isEnabled }: { isEnabled: boolean }) => ({
    data: isEnabled
      ? {
          data: {
            id: 'version-archive',
            dataStructure: { name: 'Archive' },
            version: '2.0.0',
            dataStructureVersionStatus: 'AVAILABLE',
          },
        }
      : undefined,
  }),
}))

// The picker lists Data structures from the server; the test selects one version or none.
/* eslint-disable react/boolean-prop-naming */
vi.mock('../datastructure-tab/DataModelImportModal', () => ({
  DataModelImportModal: ({
    open,
    onSelectVersion,
  }: {
    open: boolean
    onSelectVersion: (selection: Record<string, boolean>) => void
  }) =>
    open ? (
      <button type="button" onClick={() => onSelectVersion({ 'structure-archive/version-archive': true })}>
        pick archive
      </button>
    ) : null,
}))
/* eslint-enable react/boolean-prop-naming */

const API_CALL: HttpApiCallForm = {
  name: 'stations',
  method: 'GET',
  path: '/stations',
  queryParameters: [{ name: 'status', value: 'active' }],
  headers: [{ name: 'Accept', value: 'application/json' }],
  body: '',
  entriesPath: '',
  pagination: EMPTY_PAGINATION,
}

interface RenderOptions {
  apiCalls?: HttpApiCallForm[]
  isReadOnly?: boolean
  isDatasourceReleased?: boolean
  dataStructureName?: string
  dataStructureVersion?: string
  dataStructureIds?: ReadonlyMap<string, string>
  baseUrl?: string
  authentication?: HttpAuthenticationForm
  isConnectorComplete?: boolean
  focusApiCallIndex?: number
  onApiCallFocused?: () => void
}

// Happy DOM has no layout; the container gets content taller than itself.
const makeScrollable = (element: HTMLDivElement | null) => {
  if (!element) return
  Object.defineProperty(element, 'scrollHeight', { value: 1000, configurable: true })
  Object.defineProperty(element, 'clientHeight', { value: 500, configurable: true })
}

const renderApiCallsTab = (options: RenderOptions = {}) => {
  const {
    apiCalls = [],
    isReadOnly = false,
    isDatasourceReleased = false,
    dataStructureName,
    dataStructureVersion,
    dataStructureIds = new Map(),
    baseUrl = '',
    authentication = { type: 'NONE' },
    isConnectorComplete = true,
    focusApiCallIndex,
    onApiCallFocused,
  } = options
  const defaultValues: DatasourceFormDraft = {
    id: '1',
    name: 'Test Data source',
    description: 'Description',
    dataSourceStatus: 'DRAFT',
    dataStructureVersionId: null,
    connectorType: 'HTTP',
    configuration: { baseUrl, authentication, apiCalls },
  }
  let form: UseFormReturn<DatasourceFormDraft> | undefined
  let isFormDirty = false
  let remountTab: (() => void) | undefined
  let setFocusIndex: ((index: number | null | undefined) => void) | undefined

  const Wrapper = () => {
    form = useForm<DatasourceFormDraft>({
      resolver: zodResolver(DatasourceFormDraftSchema),
      mode: 'onChange',
      defaultValues,
    })
    isFormDirty = useFormState({ control: form.control }).isDirty
    const [editingApiCalls, setEditingApiCalls] = useState<ApiCallSnapshots>(new Map())
    const [collapsedSections, setCollapsedSections] = useState<CollapsedApiCallSections>(new Map())
    const [tabKey, setTabKey] = useState(0)
    remountTab = () => setTabKey(key => key + 1)
    const [focusIndex, setFocus] = useState<number | null | undefined>(focusApiCallIndex)
    setFocusIndex = setFocus
    return (
      <Form {...form}>
        <ApiCallsTab
          key={tabKey}
          form={form}
          datasourceId="1"
          isConnectorComplete={isConnectorComplete}
          isConnectorChanged={false}
          isReadOnly={isReadOnly}
          isDatasourceReleased={isDatasourceReleased}
          datasourceTitle="Weather"
          dataStructureName={dataStructureName}
          dataStructureVersion={dataStructureVersion}
          dataStructureIds={dataStructureIds}
          onDataStructureSelect={vi.fn()}
          editingApiCalls={editingApiCalls}
          collapsedSections={collapsedSections}
          onEditingApiCallsChange={setEditingApiCalls}
          onApiCallAdd={vi.fn()}
          onApiCallRemove={vi.fn()}
          onCollapsedSectionsChange={setCollapsedSections}
          focusApiCallIndex={focusIndex}
          onApiCallFocused={() => {
            onApiCallFocused?.()
            setFocus(null)
          }}
        />
      </Form>
    )
  }

  render(
    <QueryClientProvider client={new QueryClient()}>
      <div style={{ overflowY: 'hidden' }}>
        <div data-testid="scrollContainer" style={{ overflowY: 'auto' }} ref={makeScrollable}>
          {/* Like the content card: overflow auto, but it grows with its content. */}
          <div style={{ overflowY: 'auto' }}>
            <Wrapper />
          </div>
        </div>
      </div>
    </QueryClientProvider>,
  )
  const getApiCalls = () => form?.getValues('configuration.apiCalls') as HttpApiCallForm[] | undefined
  const isDirty = () => isFormDirty
  const resetForm = () => act(() => form?.reset(defaultValues))
  const remount = () => act(() => remountTab?.())
  const focusApiCall = (index: number) => act(() => setFocusIndex?.(index))
  const getApiTokenNameError = () => form?.getFieldState('configuration.authentication.name').error?.message
  const getError = (path: string) => form?.getFieldState(path as Path<DatasourceFormDraft>).error?.message
  const setServerError = (path: string) =>
    act(() => form?.setError(path as Path<DatasourceFormDraft>, { type: 'server', message: SERVER_ERROR }))
  const validate = () => act(async () => form?.trigger())
  return {
    user: userEvent.setup(),
    getApiCalls,
    isDirty,
    resetForm,
    remount,
    focusApiCall,
    getApiTokenNameError,
    getError,
    setServerError,
    validate,
  }
}

const SERVER_ERROR = 'datasources.errors.rejectedByServer'

const DISABLED_INPUT_CLASSES = DISABLED_INPUT_CLASS_NAME.split(' ')
const DISABLED_CHECKBOX_CLASSES = DISABLED_CHECKBOX_CLASS_NAME.split(' ')
const DISABLED_INPUT_CLASSES_WITHOUT_HEIGHT = DISABLED_INPUT_CLASSES.filter(className => className !== 'disabled:h-9')

const openApiCall = async (user: ReturnType<typeof userEvent.setup>) => {
  await user.click(screen.getByRole('button', { name: /^[A-Z]+ stations/ }))
}

const selectOption = async (user: ReturnType<typeof userEvent.setup>, combobox: string | RegExp, option: string) => {
  await user.click(screen.getByRole('combobox', { name: combobox }))
  await user.click(screen.getByRole('option', { name: option }))
}

const openPagination = async (user: ReturnType<typeof userEvent.setup>, typeLabel: string) => {
  await openApiCall(user)
  await user.click(screen.getByRole('checkbox', { name: 'enable' }))
  await selectOption(user, 'type.label', typeLabel)
}

describe('ApiCallsTab', () => {
  it('shows the empty state without API calls', () => {
    renderApiCallsTab()

    expect(screen.getByText('empty.title')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'add' })).toBeInTheDocument()
  })

  it('opens the API call it is asked to focus and then scrolls only its scroll container, once, also in read mode', () => {
    const scrollTo = vi.fn()
    let isOpenAtScroll: string | null = null
    scrollTo.mockImplementation(() => {
      isOpenAtScroll = screen.getByRole('button', { name: /^[A-Z]+ archive/ }).getAttribute('aria-expanded')
    })
    Element.prototype.scrollTo = scrollTo
    const onApiCallFocused = vi.fn()
    renderApiCallsTab({
      apiCalls: [API_CALL, { ...API_CALL, name: 'archive', path: '/archive' }],
      isReadOnly: true,
      focusApiCallIndex: 1,
      onApiCallFocused,
    })

    expect(screen.getByRole('button', { name: /^[A-Z]+ stations/ })).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByRole('button', { name: /^[A-Z]+ archive/ })).toHaveAttribute('aria-expanded', 'true')
    expect(scrollTo).toHaveBeenCalledTimes(1)
    expect(scrollTo.mock.contexts[0]).toBe(screen.getByTestId('scrollContainer'))
    expect(isOpenAtScroll).toBe('true')
    expect(onApiCallFocused).toHaveBeenCalledTimes(1)
  })

  it('scrolls to an open API call at once and keeps its changes revertible when it is focused', async () => {
    const scrollTo = vi.fn()
    Element.prototype.scrollTo = scrollTo
    const { user, getApiCalls, focusApiCall } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)
    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/v2')

    focusApiCall(0)
    expect(scrollTo).toHaveBeenCalledTimes(1)
    await user.click(screen.getByRole('button', { name: 'discard' }))

    expect(getApiCalls()).toEqual([API_CALL])
  })

  it('opens nothing for an API call that no longer exists', () => {
    const scrollTo = vi.fn()
    Element.prototype.scrollTo = scrollTo
    const onApiCallFocused = vi.fn()
    renderApiCallsTab({ apiCalls: [API_CALL], focusApiCallIndex: 3, onApiCallFocused })

    expect(screen.getByRole('button', { name: /^[A-Z]+ stations/ })).toHaveAttribute('aria-expanded', 'false')
    expect(scrollTo).not.toHaveBeenCalled()
    expect(onApiCallFocused).toHaveBeenCalledTimes(1)
  })

  it('creates an open API call and focuses the path', async () => {
    const { user, getApiCalls } = renderApiCallsTab()

    await user.click(screen.getByRole('button', { name: 'add' }))

    expect(getApiCalls()).toEqual([
      {
        name: '',
        method: 'GET',
        path: '',
        queryParameters: [],
        headers: [],
        body: '',
        entriesPath: '',
        pagination: EMPTY_PAGINATION,
        dataStructureVersionId: null,
      },
    ])
    await waitFor(() => expect(screen.getByRole('textbox', { name: 'path.label' })).toHaveFocus())
  })

  it('adds a second API call below the first one', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })

    await user.click(screen.getAllByRole('button', { name: 'add' }).at(-1)!)

    expect(getApiCalls()).toHaveLength(2)
    expect(getApiCalls()?.[0]).toEqual(API_CALL)
  })

  it('shows an error for a name that another API call already has', async () => {
    const { user, getError } = renderApiCallsTab({ apiCalls: [API_CALL, { ...API_CALL, name: 'archive' }] })
    await user.click(screen.getByRole('button', { name: /^[A-Z]+ archive/ }))

    const name = screen.getByRole('textbox', { name: /^name\.label/ })
    await user.clear(name)
    await user.type(name, 'stations')

    await waitFor(() =>
      expect(getError('configuration.apiCalls.1.name')).toBe('datasources.errors.apiCallNameDuplicate'),
    )
    expect(getError('configuration.apiCalls.0.name')).toBeUndefined()
  })

  describe('data structure of an API call', () => {
    it('names the data structure of the data source in the row of an API call without its own', () => {
      renderApiCallsTab({ apiCalls: [API_CALL], dataStructureName: 'ChargingStation', dataStructureVersion: '1.2.0' })

      expect(screen.getByText('ChargingStation 1.2.0')).toBeInTheDocument()
    })

    it('names the own data structure and its version in the row', () => {
      renderApiCallsTab({
        apiCalls: [{ ...API_CALL, dataStructureVersionId: 'version-archive' }],
        dataStructureName: 'ChargingStation',
        dataStructureIds: new Map([['version-archive', 'structure-archive']]),
      })

      expect(screen.getByText('Archive 2.0.0')).toBeInTheDocument()
      expect(screen.queryByText('ChargingStation')).not.toBeInTheDocument()
    })

    it('selects an own data structure and returns to the one of the data source', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL], dataStructureName: 'ChargingStation' })
      await openApiCall(user)
      expect(screen.getByRole('radio', { name: /ChargingStation/ })).toBeChecked()

      await user.click(screen.getByRole('button', { name: 'dataStructure.other' }))
      await user.click(screen.getByRole('button', { name: 'pick archive' }))
      expect(getApiCalls()?.[0].dataStructureVersionId).toBe('version-archive')

      await user.click(screen.getByRole('radio', { name: /ChargingStation/ }))
      expect(getApiCalls()?.[0].dataStructureVersionId).toBeNull()
    })

    it('shows the data structure in the closed section', async () => {
      const { user } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, dataStructureVersionId: 'version-archive' }],
        dataStructureIds: new Map([['version-archive', 'structure-archive']]),
      })
      await openApiCall(user)
      expect(screen.getByText('Archive · 2.0.0')).toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: /^dataStructure\.title/ }))

      expect(screen.getByText('Archive · 2.0.0')).toBeInTheDocument()
    })

    it('offers no other data structure when read-only', async () => {
      const { user } = renderApiCallsTab({
        apiCalls: [API_CALL],
        dataStructureName: 'ChargingStation',
        isReadOnly: true,
      })
      await openApiCall(user)

      expect(screen.getByRole('radio', { name: /ChargingStation/ })).toBeDisabled()
      expect(screen.queryByRole('button', { name: 'dataStructure.other' })).not.toBeInTheDocument()
    })
  })

  describe('connection test of an API call', () => {
    const READINGS: HttpApiCallForm = { ...API_CALL, name: 'readings', path: '/readings', queryParameters: [] }

    beforeEach(() => mockApiRequest.mockReset())

    it('opens the tested API call with only its response open', async () => {
      mockApiRequest.mockResolvedValue({
        data: {
          success: true,
          reason: null,
          message: null,
          preview: '{"id":1}',
          previewTruncated: false,
          rowCount: null,
          httpStatus: 200,
        },
      })
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL, READINGS], baseUrl: 'https://api.example.org' })

      await user.click(screen.getByRole('button', { name: 'testApiCall:stations' }))

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(mockApiRequest).toHaveBeenCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'stations' }) }),
      )
      expect(screen.queryByText('request.question')).not.toBeInTheDocument()
      expect(screen.queryByText('readings')).toBeInTheDocument()
      expect(screen.getAllByText('success')).toHaveLength(1)
      // The header of the API call and the header of its response show the status, the result line does not.
      expect(screen.getAllByText('200')).toHaveLength(2)
    })

    it('shows only the HTTP status in a closed row and opens the response on a click on it', async () => {
      mockApiRequest.mockResolvedValue({
        data: {
          success: true,
          reason: null,
          message: null,
          preview: null,
          previewTruncated: false,
          rowCount: null,
          httpStatus: 200,
        },
      })
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL], baseUrl: 'https://api.example.org' })
      await user.click(screen.getByRole('button', { name: 'testApiCall:stations' }))
      await screen.findByText('success')

      await openApiCall(user)

      expect(screen.queryByText('success')).not.toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: 'showResponse:stations' }))
      expect(screen.getByText('success')).toBeInTheDocument()
      expect(screen.queryByText('request.question')).not.toBeInTheDocument()
    })

    it('keeps the result of an API call when another API call changes', async () => {
      mockApiRequest.mockResolvedValue({
        data: {
          success: true,
          reason: null,
          message: null,
          preview: null,
          previewTruncated: false,
          rowCount: null,
          httpStatus: 200,
        },
      })
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL, READINGS], baseUrl: 'https://api.example.org' })

      await user.click(screen.getByRole('button', { name: 'testApiCall:stations' }))
      await screen.findByText('success')
      await user.click(screen.getByRole('button', { name: /^[A-Z]+ readings/ }))
      await user.type(screen.getByDisplayValue('/readings'), '/latest')

      expect(screen.getByText('success')).toBeInTheDocument()
      expect(screen.getByText('response.empty')).toBeInTheDocument()
    })

    it('asks for a confirmation before it tests an API call that can change data', async () => {
      const { user } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, method: 'DELETE' }],
        baseUrl: 'https://api.example.org',
      })

      await user.click(screen.getByRole('button', { name: 'testApiCall:stations' }))

      expect(screen.getByText('dataChanging.title')).toBeInTheDocument()
      expect(mockApiRequest).not.toHaveBeenCalled()
    })

    it('disables the test while the connector is incomplete', () => {
      renderApiCallsTab({ apiCalls: [API_CALL], baseUrl: 'https://api.example.org', isConnectorComplete: false })

      expect(screen.getByRole('button', { name: 'testApiCall:stations' })).toBeDisabled()
    })
  })

  it('shows method, name, path with query and data structure in the closed row', () => {
    renderApiCallsTab({ apiCalls: [API_CALL], dataStructureName: 'ChargingStation' })

    expect(screen.getByText('GET')).toBeInTheDocument()
    expect(screen.getByText('stations')).toBeInTheDocument()
    expect(screen.getByText('/stations?status=active')).toBeInTheDocument()
    expect(screen.getByText('ChargingStation')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'path.label' })).not.toBeInTheDocument()
  })

  it('shows the header with the data structure also in the edit view', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL], dataStructureName: 'ChargingStation' })

    await openApiCall(user)

    expect(screen.getByText('/stations?status=active')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /stations.*ChargingStation/, expanded: true })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'moreActions:stations' })).toBeInTheDocument()
  })

  it('opens the edit view on a click on the row', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })

    await openApiCall(user)

    expect(screen.getByRole('textbox', { name: 'path.label' })).toHaveValue('/stations')
  })

  it('closes the edit view with a click on the header and keeps the changes', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)
    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/active')

    await openApiCall(user)

    expect(screen.queryByRole('textbox', { name: 'path.label' })).not.toBeInTheDocument()
    expect(getApiCalls()?.[0]).toMatchObject({ path: '/stations/active' })
    expect(screen.getByRole('button', { name: /^[A-Z]+ stations/ })).toHaveAttribute('aria-expanded', 'false')
  })

  it.each([
    ['a form reset', 'resetForm'],
    ['mounting the tab again', 'remount'],
  ] as const)('keeps the request step collapsed after %s', async (_name, action) => {
    const rendered = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(rendered.user)
    await rendered.user.click(screen.getByRole('button', { name: /^request\.title/ }))

    rendered[action]()

    expect(screen.getByText('request.title')).toBeInTheDocument()
    expect(screen.queryByText('request.question')).not.toBeInTheDocument()
  })

  it('keeps the edit view of the following API call after a deletion', async () => {
    const otherApiCall = { ...API_CALL, name: 'sensors', path: '/sensors', queryParameters: [] }
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL, otherApiCall] })
    await user.click(screen.getByRole('button', { name: /^[A-Z]+ sensors/ }))

    await user.click(screen.getByRole('button', { name: 'moreActions:stations' }))
    await user.click(await screen.findByText('delete'))
    await user.click(screen.getByTestId('confirmButton'))

    expect(screen.getByRole('textbox', { name: 'path.label' })).toHaveValue('/sensors')
  })

  it('keeps the API call open after a form reset', async () => {
    const { user, resetForm } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    resetForm()

    expect(screen.getByRole('textbox', { name: 'path.label' })).toBeInTheDocument()
  })

  it('keeps the API call open after the tab is mounted again', async () => {
    const { user, remount } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    remount()

    expect(screen.getByRole('textbox', { name: 'path.label' })).toBeInTheDocument()
  })

  it('collapses and expands the request step', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)
    const requestStep = screen.getByRole('button', { name: /^request\.title/ })

    await user.click(requestStep)
    expect(screen.queryByText('request.question')).not.toBeInTheDocument()

    await user.click(requestStep)
    expect(screen.getByText('request.question')).toBeInTheDocument()
  })

  it('keeps the changes and shows the row after apply', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/v2')
    await user.click(screen.getByRole('button', { name: 'apply' }))

    expect(screen.queryByRole('textbox', { name: 'path.label' })).not.toBeInTheDocument()
    expect(screen.getByText('/stations/v2?status=active')).toBeInTheDocument()
    expect(getApiCalls()?.[0].path).toBe('/stations/v2')
  })

  it('restores path, name, query parameters and headers after cancel', async () => {
    const { user, getApiCalls, isDirty } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/v2')
    await user.clear(screen.getByRole('textbox', { name: /^name\.label/ }))
    await user.click(screen.getByRole('button', { name: 'parameters.addQuery' }))
    await user.click(screen.getByRole('button', { name: 'parameters.header remove' }))
    await user.click(screen.getByRole('button', { name: 'discard' }))

    expect(screen.queryByRole('textbox', { name: 'path.label' })).not.toBeInTheDocument()
    expect(getApiCalls()).toEqual([API_CALL])
    expect(isDirty()).toBe(false)
  })

  it('clears the errors of the discarded values after cancel', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)
    await user.type(screen.getByRole('combobox', { name: 'parameters.header name' }), ' x')
    expect(await screen.findByText('datasources.errors.invalidHeaderName')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'discard' }))

    const apiCallRow = screen.getByRole('button', { name: /^[A-Z]+ stations/ }).parentElement
    await waitFor(() => expect(apiCallRow).not.toHaveClass('border-destructive'))
    await openApiCall(user)
    expect(screen.getByRole('combobox', { name: 'parameters.header name' })).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByText('datasources.errors.invalidHeaderName')).not.toBeInTheDocument())
  })

  it('removes a created API call after cancel', async () => {
    const { user, getApiCalls } = renderApiCallsTab()
    await user.click(screen.getByRole('button', { name: 'add' }))

    await user.click(screen.getByRole('button', { name: 'discard' }))

    expect(getApiCalls()).toEqual([])
    expect(screen.getByText('empty.title')).toBeInTheDocument()
  })

  it('restores the applied values after cancel', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)
    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/v2')
    await user.click(screen.getByRole('button', { name: 'apply' }))

    await openApiCall(user)
    await user.type(screen.getByRole('textbox', { name: 'path.label' }), '/v3')
    await user.click(screen.getByRole('button', { name: 'discard' }))

    expect(getApiCalls()?.[0].path).toBe('/stations/v2')
  })

  it('shows apply and cancel while the request step is collapsed', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    await user.click(screen.getByRole('button', { name: /^request\.title/ }))

    expect(screen.getByRole('button', { name: 'apply' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'discard' })).toBeInTheDocument()
  })

  it.each([
    ['read-only', { isReadOnly: true }],
    ['released', { isDatasourceReleased: true }],
  ])('closes the view with a click on the header when %s', async (_name, options) => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL], ...options })
    await openApiCall(user)

    expect(screen.queryByRole('button', { name: 'apply' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'discard' })).not.toBeInTheDocument()
    await openApiCall(user)

    expect(screen.queryByRole('textbox', { name: 'path.label' })).not.toBeInTheDocument()
  })

  describe('copy URL', () => {
    it('copies the URL with host and shows a toast', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL], baseUrl: 'https://api.example.org/v1/' })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'copyUrl' }))

      expect(await navigator.clipboard.readText()).toBe('https://api.example.org/v1/stations?status=active')
      expect(toast.success).toHaveBeenCalledWith('copySuccess')
    })

    it('copies only the path without a host', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'copyUrl' }))

      expect(await navigator.clipboard.readText()).toBe('/stations?status=active')
    })

    it('keeps the request step open after a copy', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'copyUrl' }))

      expect(screen.getByText('request.question')).toBeInTheDocument()
    })
  })

  describe('method and body', () => {
    const POST_CALL: HttpApiCallForm = {
      ...API_CALL,
      method: 'POST',
      headers: [{ name: 'Content-Type', value: 'application/json' }],
      body: '{"status":"active"}',
    }

    const getBody = () => screen.queryByRole('textbox', { name: 'body.label' })

    it('shows the method in the closed row, in the edit header and in the method select', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [POST_CALL] })

      expect(screen.getByText('POST')).toBeInTheDocument()
      await openApiCall(user)
      expect(screen.getAllByText('POST')).toHaveLength(2)
      expect(screen.getByRole('combobox', { name: 'method.label' })).toHaveTextContent('POST')
      expect(getBody()).toHaveValue('{"status":"active"}')
    })

    it('offers all methods', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.click(screen.getByRole('combobox', { name: 'method.label' }))

      const options = screen.getAllByRole('option').map(option => option.textContent)
      expect(options).toEqual(['GET', 'POST', 'PATCH', 'PUT', 'DELETE'])
    })

    it('shows no body for GET', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      expect(getBody()).not.toBeInTheDocument()
    })

    it.each(['POST', 'PATCH', 'PUT'])('shows the body and writes it into the form for %s', async method => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await selectOption(user, 'method.label', method)
      await user.type(getBody()!, 'status=active')

      expect(screen.getByText('body.hint')).toBeInTheDocument()
      expect(getApiCalls()?.[0]).toMatchObject({ method, body: 'status=active' })
    })

    it.each(['GET', 'DELETE'])(
      'hides the body after a switch to %s and shows it again after a switch back',
      async method => {
        const { user, getApiCalls, isDirty } = renderApiCallsTab({ apiCalls: [POST_CALL] })
        await openApiCall(user)

        await selectOption(user, 'method.label', method)

        expect(getBody()).not.toBeInTheDocument()
        expect(getApiCalls()?.[0]).toMatchObject({ method })
        expect(isDirty()).toBe(true)

        await selectOption(user, 'method.label', 'POST')

        expect(getBody()).toHaveValue(POST_CALL.body)
      },
    )

    it('keeps the body after a switch to another method with a body', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [POST_CALL] })
      await openApiCall(user)

      await selectOption(user, 'method.label', 'PUT')

      expect(getApiCalls()?.[0]).toMatchObject({ method: 'PUT', body: POST_CALL.body })
    })

    it('clears the error of the body after a switch to a method without a body', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({ apiCalls: [POST_CALL] })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.body')

      await selectOption(user, 'method.label', 'GET')

      expect(getError('configuration.apiCalls.0.body')).toBeUndefined()
    })

    it('checks a kept body that is too long again after a switch to a method with a body', async () => {
      const { user, getError } = renderApiCallsTab({
        apiCalls: [{ ...POST_CALL, method: 'GET', body: 'x'.repeat(MAX_HTTP_BODY_LENGTH + 1) }],
      })
      await openApiCall(user)

      await selectOption(user, 'method.label', 'POST')

      await waitFor(() => expect(getError('configuration.apiCalls.0.body')).toBe('datasources.errors.bodyMax'))
    })

    it('clears the Content-Type error of the body when the user edits a header', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({
        apiCalls: [{ ...POST_CALL, headers: [{ name: 'Content-Type', value: '' }] }],
      })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.body')

      await user.type(screen.getByRole('combobox', { name: 'parameters.header value' }), 'application/json')

      expect(getError('configuration.apiCalls.0.body')).toBeUndefined()
    })

    it('clears the Content-Type error of the body when the user removes a header', async () => {
      const contentType = { name: 'Content-Type', value: 'application/json' }
      const { user, getError, setServerError } = renderApiCallsTab({
        apiCalls: [{ ...POST_CALL, headers: [contentType, contentType] }],
      })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.body')

      await user.click(screen.getAllByRole('button', { name: /remove$/ })[1])

      await waitFor(() => expect(getError('configuration.apiCalls.0.body')).toBeUndefined())
    })

    it('keeps the body without an error when the user edits a header', async () => {
      const { user, getError } = renderApiCallsTab({ apiCalls: [POST_CALL] })
      await openApiCall(user)

      await user.type(screen.getByRole('combobox', { name: 'parameters.header name' }), 'x')

      expect(getError('configuration.apiCalls.0.body')).toBeUndefined()
    })

    it('shows a hint for a body without a Content-Type header', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...POST_CALL, headers: [] }] })
      await openApiCall(user)

      expect(screen.getByText('body.contentTypeMissing')).toBeInTheDocument()
    })

    it('shows no Content-Type hint while the body has an error', async () => {
      const { user, setServerError } = renderApiCallsTab({ apiCalls: [{ ...POST_CALL, headers: [] }] })
      await openApiCall(user)

      setServerError('configuration.apiCalls.0.body')

      await waitFor(() => expect(screen.queryByText('body.contentTypeMissing')).not.toBeInTheDocument())
    })

    it('shows no Content-Type hint when the header is set or there is no body', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [POST_CALL] })
      await openApiCall(user)
      expect(screen.queryByText('body.contentTypeMissing')).not.toBeInTheDocument()

      await user.clear(getBody()!)
      expect(screen.queryByText('body.contentTypeMissing')).not.toBeInTheDocument()
    })

    it('restores method and body after cancel', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [POST_CALL] })
      await openApiCall(user)
      await selectOption(user, 'method.label', 'GET')

      await user.click(screen.getByRole('button', { name: 'discard' }))

      expect(getApiCalls()?.[0]).toMatchObject({ method: 'POST', body: POST_CALL.body })
    })

    it('disables method and body when read-only', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [POST_CALL], isReadOnly: true })
      await openApiCall(user)

      const method = screen.getByRole('combobox', { name: 'method.label' })
      expect(method).toBeDisabled()
      expect(method).toHaveTextContent('POST')
      expect(getBody()).toBeDisabled()
    })
  })

  describe('header suggestions', () => {
    const headerName = () => screen.getByRole('combobox', { name: 'parameters.header name' })
    const headerValue = () => screen.getByRole('combobox', { name: 'parameters.header value' })
    const optionNames = () => screen.getAllByRole('option').map(option => option.textContent)

    it('suggests common header names', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, headers: [{ name: '', value: '' }] }] })
      await openApiCall(user)

      await user.click(headerName())

      expect(optionNames()).toEqual(['Content-Type', 'Accept', 'Accept-Language'])
    })

    it('writes a chosen suggestion into the form', async () => {
      const { user, getApiCalls } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, headers: [{ name: '', value: '' }] }],
      })
      await openApiCall(user)

      await user.click(headerName())
      await user.click(screen.getByRole('option', { name: 'Accept-Language' }))

      expect(getApiCalls()?.[0].headers).toEqual([{ name: 'Accept-Language', value: '' }])
    })

    it('keeps a header name that is not suggested', async () => {
      const { user, getApiCalls } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, headers: [{ name: '', value: '' }] }],
      })
      await openApiCall(user)

      await user.type(headerName(), 'X-Api-Version')

      expect(getApiCalls()?.[0].headers).toEqual([{ name: 'X-Api-Version', value: '' }])
    })

    it('suggests media types as the value of Content-Type', async () => {
      const { user } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, headers: [{ name: 'Content-Type', value: '' }] }],
      })
      await openApiCall(user)

      await user.click(headerValue())

      expect(optionNames()).toEqual([
        'application/json',
        'application/x-www-form-urlencoded',
        'text/plain',
        'application/xml',
      ])
    })

    it.each(['X-Test', 'constructor', '__proto__'])('suggests no value for the header name %s', async name => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, headers: [{ name, value: '' }] }] })
      await openApiCall(user)

      await user.click(headerValue())

      expect(screen.queryAllByRole('option')).toHaveLength(0)
    })
  })

  it('shows query parameters before headers', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    const names = [
      ...screen.getAllByRole('textbox', { name: /name$/ }),
      ...screen.getAllByRole('combobox', { name: /name$/ }),
    ]
    expect(names.map(input => input.getAttribute('aria-label'))).toEqual([
      'parameters.query name',
      'parameters.header name',
    ])
  })

  it('adds and removes query parameters and headers', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    await user.click(screen.getByRole('button', { name: 'parameters.addQuery' }))
    await user.type(screen.getAllByRole('textbox', { name: 'parameters.query name' })[1], 'limit')
    await user.click(screen.getByRole('button', { name: 'parameters.addHeader' }))
    await user.click(screen.getAllByRole('button', { name: 'parameters.header remove' })[0])

    expect(getApiCalls()?.[0]).toMatchObject({
      queryParameters: [
        { name: 'status', value: 'active' },
        { name: 'limit', value: '' },
      ],
      headers: [{ name: '', value: '' }],
    })
  })

  describe('error of the backend at a header', () => {
    const API_CALL_WITH_HEADERS: HttpApiCallForm = {
      ...API_CALL,
      headers: [
        { name: 'Accept', value: 'application/json' },
        { name: 'X-Test', value: '5 €' },
      ],
    }

    it('keeps the error at the same header when the user removes another header', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({ apiCalls: [API_CALL_WITH_HEADERS] })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.headers.1.value')

      await user.click(screen.getAllByRole('button', { name: 'parameters.header remove' })[0])

      await waitFor(() => expect(getError('configuration.apiCalls.0.headers.0.value')).toBe(SERVER_ERROR))
      expect(screen.getByText(SERVER_ERROR)).toBeInTheDocument()
    })

    it('keeps the error when the user changes the name of another header', async () => {
      const { user, getApiCalls, getError, setServerError } = renderApiCallsTab({ apiCalls: [API_CALL_WITH_HEADERS] })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.headers.1.value')

      await user.type(screen.getAllByRole('combobox', { name: 'parameters.header name' })[0], '-2')
      await act(async () => {})

      expect(getApiCalls()?.[0].headers[0].name).toBe('Accept-2')
      expect(getError('configuration.apiCalls.0.headers.1.value')).toBe(SERVER_ERROR)
    })

    it('removes the error when the user edits the name of the header', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({ apiCalls: [API_CALL_WITH_HEADERS] })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.headers.1.name')

      await user.type(screen.getAllByRole('combobox', { name: 'parameters.header name' })[1], '-2')
      await act(async () => {})

      expect(getError('configuration.apiCalls.0.headers.1.name')).toBeUndefined()
    })

    it('removes the error of the edited header name while the body has an error', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL_WITH_HEADERS, method: 'POST', body: '{"status":"active"}' }],
      })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.headers.1.name')
      setServerError('configuration.apiCalls.0.body')

      await user.type(screen.getAllByRole('combobox', { name: 'parameters.header name' })[1], '-2')
      await act(async () => {})

      expect(getError('configuration.apiCalls.0.headers.1.name')).toBeUndefined()
    })

    it('removes the error when the user edits the header', async () => {
      const { user, getError, setServerError } = renderApiCallsTab({ apiCalls: [API_CALL_WITH_HEADERS] })
      await openApiCall(user)
      setServerError('configuration.apiCalls.0.headers.1.value')

      await user.clear(screen.getAllByRole('combobox', { name: 'parameters.header value' })[1])

      await waitFor(() => expect(getError('configuration.apiCalls.0.headers.1.value')).toBeUndefined())
    })
  })

  describe('API token name', () => {
    const API_TOKEN: HttpAuthenticationForm = { type: 'API_TOKEN', name: 'X-API-Key', value: 'key-1', in: 'HEADER' }
    const COLLISION = 'datasources.errors.apiTokenNameCollision'

    it('shows and clears the error when a header gets and loses the API token name', async () => {
      const { user, getApiTokenNameError } = renderApiCallsTab({ apiCalls: [API_CALL], authentication: API_TOKEN })
      await openApiCall(user)
      const headerName = screen.getByRole('combobox', { name: 'parameters.header name' })

      await user.clear(headerName)
      await user.type(headerName, 'x-api-key')
      await waitFor(() => expect(getApiTokenNameError()).toBe(COLLISION))
      expect(screen.getByText('datasources.errors.parameterApiTokenDuplicate')).toBeInTheDocument()

      await user.type(headerName, '-2')
      await waitFor(() => expect(getApiTokenNameError()).toBeUndefined())
      expect(screen.queryByText('datasources.errors.parameterApiTokenDuplicate')).not.toBeInTheDocument()
    })

    it('clears the error when the API call with the API token name is deleted', async () => {
      const { user, getApiTokenNameError } = renderApiCallsTab({ apiCalls: [API_CALL], authentication: API_TOKEN })
      await openApiCall(user)
      const headerName = screen.getByRole('combobox', { name: 'parameters.header name' })
      await user.clear(headerName)
      await user.type(headerName, 'X-API-Key')
      await user.click(screen.getByRole('button', { name: 'apply' }))
      await waitFor(() => expect(getApiTokenNameError()).toBe(COLLISION))

      await user.click(screen.getByRole('button', { name: 'moreActions:stations' }))
      await user.click(await screen.findByText('delete'))
      await user.click(screen.getByTestId('confirmButton'))

      await waitFor(() => expect(getApiTokenNameError()).toBeUndefined())
    })

    it('clears the error when the change of the header is cancelled', async () => {
      const { user, getApiTokenNameError } = renderApiCallsTab({ apiCalls: [API_CALL], authentication: API_TOKEN })
      await openApiCall(user)
      const headerName = screen.getByRole('combobox', { name: 'parameters.header name' })
      await user.clear(headerName)
      await user.type(headerName, 'X-API-Key')
      await waitFor(() => expect(getApiTokenNameError()).toBe(COLLISION))

      await user.click(screen.getByRole('button', { name: 'discard' }))

      await waitFor(() => expect(getApiTokenNameError()).toBeUndefined())
    })
  })

  it('deletes the API call after confirmation', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })

    await user.click(screen.getByRole('button', { name: 'moreActions:stations' }))
    await user.click(await screen.findByText('delete'))
    expect(screen.getByText('delete.description:stations')).toBeInTheDocument()
    await user.click(screen.getByTestId('confirmButton'))

    expect(getApiCalls()).toEqual([])
    expect(screen.getByRole('button', { name: 'add' })).toBeInTheDocument()
  })

  it('keeps the API call when the deletion is cancelled', async () => {
    const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })

    await user.click(screen.getByRole('button', { name: 'moreActions:stations' }))
    await user.click(await screen.findByText('delete'))
    await user.click(screen.getByTestId('discardButton'))

    expect(getApiCalls()).toHaveLength(1)
    expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
  })

  it('shows the path error', async () => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
    await openApiCall(user)

    await user.clear(screen.getByRole('textbox', { name: 'path.label' }))
    await user.type(screen.getByRole('textbox', { name: 'path.label' }), 'stations')

    expect(await screen.findByText('datasources.errors.invalidPath')).toBeInTheDocument()
  })

  it.each([
    ['read-only', { isReadOnly: true }],
    ['released', { isDatasourceReleased: true }],
  ])('allows no changes when %s', async (_name, options) => {
    const { user } = renderApiCallsTab({ apiCalls: [API_CALL], ...options })

    expect(screen.queryByRole('button', { name: 'moreActions:stations' })).not.toBeInTheDocument()
    await openApiCall(user)

    const inputs = screen.getAllByRole('textbox')
    inputs.forEach(input => expect(input).toBeDisabled())
    const pathInput = screen.getByRole('textbox', { name: 'path.label' })
    const nameInput = screen.getByRole('textbox', { name: /^name\.label/ })
    const parameterInputs = inputs.filter(input => input !== pathInput && input !== nameInput)
    parameterInputs.forEach(input => expect(input).toHaveClass(...DISABLED_INPUT_CLASSES))
    expect(pathInput).toHaveClass('disabled:opacity-100')
    expect(pathInput.closest('[data-slot="input-group"]')).toHaveClass('h-12', 'border-transparent', 'shadow-none')
    expect(nameInput).toHaveClass(...DISABLED_INPUT_CLASSES_WITHOUT_HEIGHT, 'h-12', 'disabled:h-12')
    expect(nameInput).not.toHaveClass('disabled:h-9')
    expect(screen.queryByRole('button', { name: 'parameters.addQuery' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'parameters.addHeader' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /remove$/ })).not.toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'method.label' }).querySelector('svg')).not.toBeInTheDocument()
  })

  describe('pagination', () => {
    it('shows the fields with start page 0 when checked', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      expect(screen.queryByRole('textbox', { name: /^pageParameter\.label/ })).not.toBeInTheDocument()

      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      expect(screen.getByRole('combobox', { name: 'type.label' })).toBeEnabled()
      expect(screen.getByRole('textbox', { name: 'startPage.label' })).toHaveValue('0')
      expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_PAGINATION, isEnabled: true })
    })

    it('keeps the values when unchecked and checked again', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination: PAGINATION_FORM }] })
      await openApiCall(user)

      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      expect(getApiCalls()?.[0].pagination).toEqual({ ...PAGINATION_FORM, isEnabled: false })

      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      expect(getApiCalls()?.[0].pagination).toEqual(PAGINATION_FORM)
      expect(screen.getByRole('textbox', { name: /^pageParameter\.label/ })).toHaveValue('page')
    })

    it('hides only the fields when unchecked', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination: PAGINATION_FORM }] })
      await openApiCall(user)

      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      expect(screen.getByRole('checkbox', { name: 'enable' })).toBeInTheDocument()
      expect(screen.queryByRole('textbox', { name: /^pageParameter\.label/ })).not.toBeInTheDocument()
    })

    it('writes the entered values into the form', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      await user.type(screen.getByRole('textbox', { name: /^pageParameter\.label/ }), 'page')
      await user.type(screen.getByRole('textbox', { name: /^pageSizeParameter\.label/ }), 'size')
      await user.type(screen.getByRole('textbox', { name: /^pageSize\.label/ }), '100')
      await user.clear(screen.getByRole('textbox', { name: 'startPage.label' }))
      await user.type(screen.getByRole('textbox', { name: 'startPage.label' }), '1')
      await user.type(screen.getByRole('textbox', { name: 'endPage.label' }), '10')

      expect(getApiCalls()?.[0].pagination).toEqual(PAGINATION_FORM)
    })

    it('shows the page size error and marks the field as invalid', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      await user.type(screen.getByRole('textbox', { name: /^pageSize\.label/ }), '0')

      expect(await screen.findByText('datasources.errors.pageSizeMin')).toBeInTheDocument()
      expect(screen.getByRole('textbox', { name: /^pageSize\.label/ })).toHaveAttribute('aria-invalid', 'true')
    })

    it('hides the errors when unchecked', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))
      await user.type(screen.getByRole('textbox', { name: /^pageSize\.label/ }), '0')
      expect(await screen.findByText('datasources.errors.pageSizeMin')).toBeInTheDocument()

      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      await waitFor(() => expect(screen.queryByText('datasources.errors.pageSizeMin')).not.toBeInTheDocument())
    })

    it('shows the error at both fields and clears it when the page size parameter has the page parameter name', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))
      await user.type(screen.getByRole('textbox', { name: /^pageParameter\.label/ }), 'page')
      await user.type(screen.getByRole('textbox', { name: /^pageSizeParameter\.label/ }), 'page')
      expect(await screen.findAllByText('datasources.errors.paginationParameterDuplicate')).toHaveLength(2)

      await user.type(screen.getByRole('textbox', { name: /^pageParameter\.label/ }), 's')

      await waitFor(() =>
        expect(screen.queryByText('datasources.errors.paginationParameterDuplicate')).not.toBeInTheDocument(),
      )
    })

    it('restores the pagination after cancel', async () => {
      const apiCall = { ...API_CALL, pagination: PAGINATION_FORM }
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [apiCall] })
      await openApiCall(user)

      await user.type(screen.getByRole('textbox', { name: /^pageSize\.label/ }), '0')
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))
      await user.click(screen.getByRole('button', { name: 'discard' }))

      expect(getApiCalls()).toEqual([apiCall])
    })

    it.each([
      ['read-only', { isReadOnly: true }],
      ['released', { isDatasourceReleased: true }],
    ])('disables the checkbox and the fields when %s', async (_name, options) => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination: PAGINATION_FORM }], ...options })
      await openApiCall(user)

      expect(screen.getByRole('checkbox', { name: 'enable' })).toBeDisabled()
      expect(screen.getByRole('combobox', { name: 'type.label' })).toBeDisabled()
      expect(screen.getByRole('textbox', { name: /^pageParameter\.label/ })).toBeDisabled()
      expect(screen.getByRole('textbox', { name: 'endPage.label' })).toBeDisabled()
      const checkbox = screen.getByRole('checkbox', { name: 'enable' })
      expect(checkbox).toHaveClass('border-input', 'disabled:opacity-50')
      DISABLED_CHECKBOX_CLASSES.forEach(className => expect(checkbox).not.toHaveClass(className))
      const fields = [...screen.getAllByRole('combobox'), ...screen.getAllByRole('textbox')]
      const requestFields = [
        screen.getByRole('combobox', { name: 'method.label' }),
        screen.getByRole('textbox', { name: 'path.label' }),
        screen.getByRole('textbox', { name: /^name\.label/ }),
      ]
      const paginationFields = fields.filter(field => !requestFields.includes(field))
      paginationFields.forEach(field => expect(field).toHaveClass(...DISABLED_INPUT_CLASSES))
    })

    it('disables the cursor fields when read-only', async () => {
      const { user } = renderApiCallsTab({
        apiCalls: [{ ...API_CALL, pagination: CURSOR_PAGINATION_FORM }],
        isReadOnly: true,
      })
      await openApiCall(user)

      const cursorIn = screen.getByRole('combobox', { name: 'cursorIn.label' })
      expect(cursorIn).toBeDisabled()
      expect(cursorIn).toHaveClass(...DISABLED_INPUT_CLASSES)
      const labels = [/^cursorPath\.label/, /^cursorParameter\.label/, 'limitParameter.label', 'limit.label']
      labels.forEach(name => {
        const field = screen.getByRole('textbox', { name })
        expect(field).toBeDisabled()
        expect(field).toHaveClass(...DISABLED_INPUT_CLASSES)
      })
    })

    it('offers all pagination types', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('checkbox', { name: 'enable' }))

      await user.click(screen.getByRole('combobox', { name: 'type.label' }))

      expect(screen.getByRole('option', { name: 'type.pageNumber' })).toBeInTheDocument()
      expect(screen.getByRole('option', { name: 'type.limitOffset' })).toBeInTheDocument()
      expect(screen.getByRole('option', { name: 'type.cursor' })).toBeInTheDocument()
    })

    describe('next link', () => {
      it('shows only the next link fields and the response hint', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.nextLink')

        expect(screen.getByText('nextLinkHint')).toBeInTheDocument()
        expect(screen.queryByText('cursorHint')).not.toBeInTheDocument()
        expect(screen.getByRole('combobox', { name: 'nextLinkPath.label' })).toHaveTextContent(
          'nextLinkPath.placeholder',
        )
        expect(screen.getByText('nextLinkPath.label', { selector: 'label' })).toHaveTextContent('nextLinkPath.label*')
        expect(screen.getByRole('textbox', { name: 'maxLinks.label' })).toHaveValue('')
        for (const name of [
          'pageParameter',
          'pageSizeParameter',
          'pageSize',
          'startPage',
          'endPage',
          'offsetParameter',
          'offset',
          'limitParameter',
          'limit',
          'countPath',
          'cursorPath',
          'cursorParameter',
        ]) {
          expect(screen.queryByRole('textbox', { name: new RegExp(`^${name}\\.label`) })).not.toBeInTheDocument()
        }
        expect(screen.queryByRole('combobox', { name: 'cursorIn.label' })).not.toBeInTheDocument()
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_NEXT_LINK_PAGINATION, isEnabled: true })
      })

      it.each([
        ['links.next', '$.links.next'],
        ['_links.next.href', '$._links.next.href'],
        ['@odata.nextLink', "$['@odata.nextLink']"],
        ['@iot.nextLink', "$['@iot.nextLink']"],
      ])('sends the JSON path for %s and max links', async (label, nextLinkPath) => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.nextLink')
        await user.click(screen.getByRole('combobox', { name: 'nextLinkPath.label' }))
        expect(screen.getAllByRole('option', { hidden: false })).toHaveLength(5)
        await user.click(screen.getByRole('option', { name: label }))
        await user.type(screen.getByRole('textbox', { name: 'maxLinks.label' }), '50')
        expect(getApiCalls()?.[0].pagination).toEqual({ ...NEXT_LINK_PAGINATION_FORM, nextLinkPath })
      })

      it('allows an empty next link field in a draft', async () => {
        const { user, getApiCalls, validate } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.nextLink')
        await validate()
        expect(screen.queryByText('common.errors.required')).not.toBeInTheDocument()
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_NEXT_LINK_PAGINATION, isEnabled: true })
      })

      it.each(['0', '-1', '1.5'])('shows the max links error at its field for %s', async value => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.nextLink')
        const field = screen.getByRole('textbox', { name: 'maxLinks.label' })
        await user.type(field, value)
        await waitFor(() => expect(field).toHaveAccessibleDescription('datasources.errors.limitInteger'))
        await user.clear(field)
        await waitFor(() => expect(field).toHaveAccessibleDescription(''))
      })

      it('loads saved values in the edit form', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination: NEXT_LINK_PAGINATION_FORM }] })
        await openApiCall(user)
        expect(screen.getByRole('combobox', { name: 'type.label' })).toHaveTextContent('type.nextLink')
        expect(screen.getByRole('combobox', { name: 'nextLinkPath.label' })).toHaveTextContent('@odata.nextLink')
        expect(screen.getByRole('textbox', { name: 'maxLinks.label' })).toHaveValue('50')
      })

      it.each([
        ['read-only', { isReadOnly: true }],
        ['released', { isDatasourceReleased: true }],
      ])('displays saved values in the %s view with disabled fields', async (_name, options) => {
        const { user } = renderApiCallsTab({
          apiCalls: [{ ...API_CALL, pagination: NEXT_LINK_PAGINATION_FORM }],
          ...options,
        })
        await openApiCall(user)
        for (const name of ['type.label', 'nextLinkPath.label']) {
          const field = screen.getByRole('combobox', { name })
          expect(field).toBeDisabled()
          expect(field).toHaveClass(...DISABLED_INPUT_CLASSES)
        }
        expect(screen.getByRole('combobox', { name: 'nextLinkPath.label' })).toHaveTextContent('@odata.nextLink')
        const maxLinks = screen.getByRole('textbox', { name: 'maxLinks.label' })
        expect(maxLinks).toBeDisabled()
        expect(maxLinks).toHaveClass(...DISABLED_INPUT_CLASSES)
        expect(maxLinks).toHaveValue('50')
      })

      it('shows an unsupported stored path in the read-only view', async () => {
        const { user } = renderApiCallsTab({
          apiCalls: [{ ...API_CALL, pagination: { ...NEXT_LINK_PAGINATION_FORM, nextLinkPath: '$.custom.next' } }],
          isReadOnly: true,
        })
        await openApiCall(user)
        expect(screen.getByRole('combobox', { name: 'nextLinkPath.label' })).toHaveTextContent('$.custom.next')
      })

      it('keeps an unsupported path unchanged until a choice is made', async () => {
        const pagination = { ...NEXT_LINK_PAGINATION_FORM, nextLinkPath: '$.custom.next' }
        const { user, getApiCalls, isDirty, validate } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination }] })
        await openApiCall(user)
        const field = screen.getByRole('combobox', { name: 'nextLinkPath.label' })
        expect(field).not.toHaveTextContent('$.custom.next')
        expect(getApiCalls()?.[0].pagination).toEqual(pagination)
        expect(isDirty()).toBe(false)
        await validate()
        expect(screen.getByText('datasources.errors.nextLinkChoice')).toBeInTheDocument()
        await user.click(field)
        expect(screen.queryByRole('option', { name: '$.custom.next' })).not.toBeInTheDocument()
        await user.click(screen.getByRole('option', { name: 'links.next' }))
        await waitFor(() => expect(screen.queryByText('datasources.errors.nextLinkChoice')).not.toBeInTheDocument())
        expect(getApiCalls()?.[0].pagination).toEqual({ ...pagination, nextLinkPath: '$.links.next' })
        expect(isDirty()).toBe(true)
        await user.click(screen.getByRole('button', { name: 'discard' }))
        expect(getApiCalls()?.[0].pagination).toEqual(pagination)
        expect(isDirty()).toBe(false)
      })

      it.each([
        ['type.pageNumber', PAGINATION_FORM, EMPTY_PAGINATION],
        ['type.limitOffset', LIMIT_OFFSET_PAGINATION_FORM, EMPTY_LIMIT_OFFSET_PAGINATION],
        ['type.cursor', CURSOR_PAGINATION_FORM, EMPTY_CURSOR_PAGINATION],
      ])('clears values on switches from and back to %s', async (typeLabel, pagination, emptyPagination) => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination }] })
        await openApiCall(user)
        await selectOption(user, 'type.label', 'type.nextLink')
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_NEXT_LINK_PAGINATION, isEnabled: true })
        await selectOption(user, 'nextLinkPath.label', '@odata.nextLink')
        await user.type(screen.getByRole('textbox', { name: 'maxLinks.label' }), '50')
        await selectOption(user, 'type.label', typeLabel)
        expect(getApiCalls()?.[0].pagination).toEqual({ ...emptyPagination, isEnabled: true })
        expect(screen.queryByRole('combobox', { name: 'nextLinkPath.label' })).not.toBeInTheDocument()
        expect(screen.queryByRole('textbox', { name: 'maxLinks.label' })).not.toBeInTheDocument()
      })
    })

    describe('cursor', () => {
      it('shows the cursor fields and the hint instead of the page number fields', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })

        await openPagination(user, 'type.cursor')

        expect(screen.getByText('cursorHint')).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: /^cursorPath\.label/ })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'limit.label' })).toBeInTheDocument()
        expect(screen.queryByRole('textbox', { name: /^pageParameter\.label/ })).not.toBeInTheDocument()
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_CURSOR_PAGINATION, isEnabled: true })
      })

      it('clears the cursor values when switching back to page number', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorPath\.label/ }), '$.next')

        await selectOption(user, 'type.label', 'type.pageNumber')

        expect(screen.queryByText('cursorHint')).not.toBeInTheDocument()
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_PAGINATION, isEnabled: true })
      })

      it('sends the cursor as query parameter by default and as header when selected', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        expect(screen.getByRole('combobox', { name: /^cursorIn\.label/ })).toHaveTextContent('cursorIn.query')

        await selectOption(user, /^cursorIn\.label/, 'cursorIn.header')

        expect(getApiCalls()?.[0].pagination).toMatchObject({ cursorIn: 'HEADER' })
      })

      it('marks the form as dirty only while the cursor location differs from the saved one', async () => {
        const { user, isDirty } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, pagination: CURSOR_PAGINATION_FORM }] })
        await openApiCall(user)

        await selectOption(user, 'cursorIn.label', 'cursorIn.header')
        expect(isDirty()).toBe(true)

        await selectOption(user, 'cursorIn.label', 'cursorIn.query')
        expect(isDirty()).toBe(false)
      })

      it('writes the entered values into the form', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')

        await user.type(screen.getByRole('textbox', { name: /^cursorPath\.label/ }), '$.next_cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        await user.type(screen.getByRole('textbox', { name: 'limitParameter.label' }), 'limit')
        await user.type(screen.getByRole('textbox', { name: 'limit.label' }), '20')

        expect(getApiCalls()?.[0].pagination).toEqual(CURSOR_PAGINATION_FORM)
      })

      it('marks cursor path, cursor parameter and send cursor as as required', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })

        await openPagination(user, 'type.cursor')

        expect(screen.getByRole('textbox', { name: 'cursorPath.label *' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'cursorParameter.label *' })).toBeInTheDocument()
        const cursorInLabel = screen.getByText('cursorIn.label', { selector: 'label' })
        expect(cursorInLabel).toHaveTextContent('cursorIn.label*')
        expect(cursorInLabel).toHaveAttribute('for', screen.getByRole('combobox', { name: 'cursorIn.label' }).id)
        expect(screen.getByRole('textbox', { name: 'limitParameter.label' })).toBeInTheDocument()
      })

      it('shows the error of an invalid cursor path', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')

        await user.type(screen.getByRole('textbox', { name: /^cursorPath\.label/ }), 'next')

        expect(await screen.findByText('datasources.errors.invalidCursorPath')).toBeInTheDocument()
      })

      it('checks the cursor parameter again when the cursor is sent as header', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'my cursor')
        expect(screen.queryByText('datasources.errors.invalidHeaderName')).not.toBeInTheDocument()

        await selectOption(user, /^cursorIn\.label/, 'cursorIn.header')

        expect(await screen.findByText('datasources.errors.invalidHeaderName')).toBeInTheDocument()
      })

      it('shows and clears the error when a query parameter gets and loses the cursor name', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        const queryParameterName = screen.getByRole('textbox', { name: 'parameters.query name' })

        await user.clear(queryParameterName)
        await user.type(queryParameterName, 'cursor')
        expect(await screen.findByText('datasources.errors.paginationQueryDuplicate')).toBeInTheDocument()

        await user.type(queryParameterName, 's')
        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.paginationQueryDuplicate')).not.toBeInTheDocument(),
        )
      })

      it('shows the error also at the query parameter with the cursor name', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        const queryParameterName = screen.getByRole('textbox', { name: 'parameters.query name' })

        await user.clear(queryParameterName)
        await user.type(queryParameterName, 'cursor')

        expect(await screen.findByText('datasources.errors.parameterPaginationDuplicate')).toBeInTheDocument()
        expect(screen.getByText('datasources.errors.paginationQueryDuplicate')).toBeInTheDocument()
      })

      it('clears the error at the query parameter when the cursor parameter changes', async () => {
        const apiCall = { ...API_CALL, queryParameters: [{ name: 'cursor', value: 'x' }] }
        const { user } = renderApiCallsTab({ apiCalls: [apiCall] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        expect(await screen.findByText('datasources.errors.parameterPaginationDuplicate')).toBeInTheDocument()

        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 's')

        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.parameterPaginationDuplicate')).not.toBeInTheDocument(),
        )
      })

      it('clears the error at the query parameter when the pagination is unchecked', async () => {
        const apiCall = { ...API_CALL, queryParameters: [{ name: 'cursor', value: 'x' }] }
        const { user } = renderApiCallsTab({ apiCalls: [apiCall] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        expect(await screen.findByText('datasources.errors.parameterPaginationDuplicate')).toBeInTheDocument()

        await user.click(screen.getByRole('checkbox', { name: 'enable' }))

        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.parameterPaginationDuplicate')).not.toBeInTheDocument(),
        )
      })

      it('clears the error when the query parameter with the cursor name is removed', async () => {
        const apiCall = { ...API_CALL, queryParameters: [{ name: 'cursor', value: 'x' }] }
        const { user } = renderApiCallsTab({ apiCalls: [apiCall] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        expect(await screen.findByText('datasources.errors.paginationQueryDuplicate')).toBeInTheDocument()

        await user.click(screen.getByRole('button', { name: 'parameters.query remove' }))

        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.paginationQueryDuplicate')).not.toBeInTheDocument(),
        )
      })

      it('shows and clears the error when a header gets the cursor name and is removed', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await selectOption(user, /^cursorIn\.label/, 'cursorIn.header')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        const headerName = screen.getByRole('combobox', { name: 'parameters.header name' })

        await user.clear(headerName)
        await user.type(headerName, 'Cursor')
        expect(await screen.findByText('datasources.errors.paginationHeaderDuplicate')).toBeInTheDocument()

        await user.click(screen.getByRole('button', { name: 'parameters.header remove' }))
        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.paginationHeaderDuplicate')).not.toBeInTheDocument(),
        )
      })

      it('shows no error of the old values after switching the type', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorPath\.label/ }), 'next')
        expect(await screen.findByText('datasources.errors.invalidCursorPath')).toBeInTheDocument()

        await selectOption(user, 'type.label', 'type.pageNumber')
        await selectOption(user, 'type.label', 'type.cursor')

        expect(screen.getByRole('textbox', { name: /^cursorPath\.label/ })).toHaveValue('')
        expect(screen.queryByText('datasources.errors.invalidCursorPath')).not.toBeInTheDocument()
      })

      it('clears the duplicate error at both fields when the cursor parameter changes', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.cursor')
        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 'cursor')
        await user.type(screen.getByRole('textbox', { name: 'limitParameter.label' }), 'cursor')
        expect(await screen.findAllByText('datasources.errors.paginationParameterDuplicate')).toHaveLength(2)

        await user.type(screen.getByRole('textbox', { name: /^cursorParameter\.label/ }), 's')

        await waitFor(() =>
          expect(screen.queryByText('datasources.errors.paginationParameterDuplicate')).not.toBeInTheDocument(),
        )
      })
    })

    describe('limit/offset', () => {
      it('shows the limit/offset fields instead of the page number fields', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })

        await openPagination(user, 'type.limitOffset')

        expect(screen.getByRole('textbox', { name: /^offsetParameter\.label/ })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'offset.label' })).toHaveValue('0')
        expect(screen.getByRole('textbox', { name: 'limitParameter.label' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'limit.label' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'countPath.label' })).toBeInTheDocument()
        expect(screen.queryByRole('textbox', { name: /^pageParameter\.label/ })).not.toBeInTheDocument()
        expect(screen.queryByText('cursorHint')).not.toBeInTheDocument()
        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_LIMIT_OFFSET_PAGINATION, isEnabled: true })
      })

      it('clears the limit/offset values when switching to cursor', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.limitOffset')
        await user.type(screen.getByRole('textbox', { name: /^offsetParameter\.label/ }), 'offset')

        await selectOption(user, 'type.label', 'type.cursor')

        expect(getApiCalls()?.[0].pagination).toEqual({ ...EMPTY_CURSOR_PAGINATION, isEnabled: true })
      })

      it('writes the entered values into the form', async () => {
        const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.limitOffset')

        await user.type(screen.getByRole('textbox', { name: /^offsetParameter\.label/ }), 'offset')
        await user.clear(screen.getByRole('textbox', { name: 'offset.label' }))
        await user.type(screen.getByRole('textbox', { name: 'offset.label' }), '80')
        await user.type(screen.getByRole('textbox', { name: 'limitParameter.label' }), 'limit')
        await user.type(screen.getByRole('textbox', { name: 'limit.label' }), '20')
        await user.type(screen.getByRole('textbox', { name: 'countPath.label' }), '$.meta.count')

        expect(getApiCalls()?.[0].pagination).toEqual(LIMIT_OFFSET_PAGINATION_FORM)
      })

      it('marks only the offset parameter as required', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })

        await openPagination(user, 'type.limitOffset')

        expect(screen.getByRole('textbox', { name: 'offsetParameter.label *' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'offset.label' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'limitParameter.label' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'limit.label' })).toBeInTheDocument()
        expect(screen.getByRole('textbox', { name: 'countPath.label' })).toBeInTheDocument()
      })

      it.each([
        ['offset.label', '-1', 'pageNumberInteger'],
        ['limit.label', '0', 'limitInteger'],
        ['countPath.label', 'meta.count', 'invalidCountPath'],
      ])('shows the error of an invalid value in %s', async (label, value, error) => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.limitOffset')
        const field = screen.getByRole('textbox', { name: label })

        await user.clear(field)
        await user.type(field, value)

        await waitFor(() => expect(field).toHaveAccessibleDescription(`datasources.errors.${error}`))
      })

      it('shows and clears the error when a query parameter gets and loses the offset parameter name', async () => {
        const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
        await openPagination(user, 'type.limitOffset')
        const offsetParameter = screen.getByRole('textbox', { name: /^offsetParameter\.label/ })
        await user.type(offsetParameter, 'offset')
        const queryParameterName = screen.getByRole('textbox', { name: 'parameters.query name' })

        await user.clear(queryParameterName)
        await user.type(queryParameterName, 'offset')
        await waitFor(() =>
          expect(offsetParameter).toHaveAccessibleDescription('datasources.errors.paginationQueryDuplicate'),
        )
        expect(queryParameterName).toHaveAccessibleDescription('datasources.errors.parameterPaginationDuplicate')

        await user.type(queryParameterName, 's')
        await waitFor(() => expect(offsetParameter).toHaveAccessibleDescription(''))
        expect(queryParameterName).toHaveAccessibleDescription('')
      })

      it('disables the limit/offset fields when read-only', async () => {
        const { user } = renderApiCallsTab({
          apiCalls: [{ ...API_CALL, pagination: LIMIT_OFFSET_PAGINATION_FORM }],
          isReadOnly: true,
        })
        await openApiCall(user)

        const labels = [
          /^offsetParameter\.label/,
          'offset.label',
          'limitParameter.label',
          'limit.label',
          'countPath.label',
        ]
        labels.forEach(name => {
          const field = screen.getByRole('textbox', { name })
          expect(field).toBeDisabled()
          expect(field).toHaveClass(...DISABLED_INPUT_CLASSES)
        })
      })
    })

    it('collapses and expands the pagination section', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      const paginationSection = screen.getByRole('button', { name: 'title' })

      await user.click(paginationSection)
      expect(screen.queryByRole('checkbox', { name: 'enable' })).not.toBeInTheDocument()

      await user.click(paginationSection)
      expect(screen.getByRole('checkbox', { name: 'enable' })).toBeInTheDocument()
    })
  })

  describe('response path to entries', () => {
    it('shows the field, the description and the summary without a path', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      expect(screen.getByText('entries.description')).toBeInTheDocument()
      expect(screen.getByRole('textbox', { name: /^entries\.pathLabel/ })).toBeInTheDocument()
      expect(screen.getByText('entries.summaryEmpty')).toBeInTheDocument()
      expect(screen.queryByText('entries.summaryWithPath')).not.toBeInTheDocument()
    })

    it('shows the summary with a path when one is entered', async () => {
      const { user, getApiCalls } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.type(screen.getByRole('textbox', { name: /^entries\.pathLabel/ }), '$.data')

      expect(screen.getByText('entries.summaryWithPath')).toBeInTheDocument()
      expect(screen.queryByText('entries.summaryEmpty')).not.toBeInTheDocument()
      expect(getApiCalls()?.[0].entriesPath).toBe('$.data')
    })

    it('shows an error at the field for an invalid path', async () => {
      const { user, getError } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.type(screen.getByRole('textbox', { name: /^entries\.pathLabel/ }), 'next_cursor')

      await waitFor(() =>
        expect(getError('configuration.apiCalls.0.entriesPath')).toBe('datasources.errors.invalidEntriesPath'),
      )
      expect(screen.getByText('datasources.errors.invalidEntriesPath')).toBeInTheDocument()
    })

    it('marks only the section with the error, also when closed', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      const getSection = (title: RegExp) => screen.getByRole('button', { name: title }).parentElement
      expect(getSection(/^entries\.title/)).not.toHaveClass('border-destructive')

      await user.type(screen.getByRole('textbox', { name: /^entries\.pathLabel/ }), 'next_cursor')
      await user.click(screen.getByRole('button', { name: 'collapseAll' }))

      await waitFor(() => expect(getSection(/^entries\.title/)).toHaveClass('border-destructive'))
      expect(getSection(/^request\.title/)).not.toHaveClass('border-destructive')
      expect(getSection(/^dataStructure\.title/)).not.toHaveClass('border-destructive')
      expect(getSection(/^title$/)).not.toHaveClass('border-destructive')
    })

    it('closes and opens with collapse all and keeps the summary when closed', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'collapseAll' }))

      expect(screen.queryByText('entries.description')).not.toBeInTheDocument()
      expect(screen.getByText('entries.summaryEmpty')).toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: 'expandAll' }))

      expect(screen.getByText('entries.description')).toBeInTheDocument()
    })

    it('shows the summary with a saved path when closed', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, entriesPath: '$.data' }] })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'collapseAll' }))

      expect(screen.queryByText('entries.description')).not.toBeInTheDocument()
      expect(screen.getByText('entries.summaryWithPath')).toBeInTheDocument()
    })

    it('shows a saved path disabled in the read-only view', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [{ ...API_CALL, entriesPath: '$.data' }], isReadOnly: true })
      await openApiCall(user)

      const field = screen.getByRole('textbox', { name: /^entries\.pathLabel/ })
      expect(field).toHaveValue('$.data')
      expect(field).toBeDisabled()
    })
  })

  describe('pagination notice for the path to entries', () => {
    it('replaces the cursor hint with the notice when a path to entries is set', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openPagination(user, 'type.cursor')

      expect(screen.getByText('cursorHint')).toBeInTheDocument()
      expect(screen.queryByText('entriesNotice')).not.toBeInTheDocument()

      await user.type(screen.getByRole('textbox', { name: /^entries\.pathLabel/ }), '$.data')

      expect(screen.getByText('entriesNotice')).toBeInTheDocument()
      expect(screen.queryByText('cursorHint')).not.toBeInTheDocument()
    })

    it('shows the notice for page number pagination only when a path to entries is set', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openPagination(user, 'type.pageNumber')

      expect(screen.queryByText('entriesNotice')).not.toBeInTheDocument()
      expect(screen.queryByText('cursorHint')).not.toBeInTheDocument()

      await user.type(screen.getByRole('textbox', { name: /^entries\.pathLabel/ }), '$.data')

      expect(screen.getByText('entriesNotice')).toBeInTheDocument()
    })
  })

  describe('collapse all', () => {
    it('collapses and expands request and pagination together', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'collapseAll' }))
      expect(screen.queryByText('request.question')).not.toBeInTheDocument()
      expect(screen.queryByRole('checkbox', { name: 'enable' })).not.toBeInTheDocument()

      await user.click(screen.getByRole('button', { name: 'expandAll' }))
      expect(screen.getByText('request.question')).toBeInTheDocument()
      expect(screen.getByRole('checkbox', { name: 'enable' })).toBeInTheDocument()
    })

    it('collapses all when only one section is open', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('button', { name: /^request\.title/ }))

      await user.click(screen.getByRole('button', { name: 'collapseAll' }))

      expect(screen.queryByRole('checkbox', { name: 'enable' })).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'expandAll' })).toBeInTheDocument()
    })

    it('opens all sections when the edit view opens again', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(user)
      await user.click(screen.getByRole('button', { name: 'collapseAll' }))
      await user.click(screen.getByRole('button', { name: 'apply' }))

      await openApiCall(user)

      expect(screen.getByText('request.question')).toBeInTheDocument()
      expect(screen.getByRole('checkbox', { name: 'enable' })).toBeInTheDocument()
    })

    it.each([
      ['a form reset', 'resetForm'],
      ['mounting the tab again', 'remount'],
    ] as const)('keeps all sections collapsed after %s', async (_name, action) => {
      const rendered = renderApiCallsTab({ apiCalls: [API_CALL] })
      await openApiCall(rendered.user)
      await rendered.user.click(screen.getByRole('button', { name: 'collapseAll' }))

      rendered[action]()

      expect(screen.queryByText('request.question')).not.toBeInTheDocument()
      expect(screen.queryByRole('checkbox', { name: 'enable' })).not.toBeInTheDocument()
    })

    it('is available when read-only', async () => {
      const { user } = renderApiCallsTab({ apiCalls: [API_CALL], isReadOnly: true })
      await openApiCall(user)

      await user.click(screen.getByRole('button', { name: 'collapseAll' }))

      expect(screen.queryByText('request.question')).not.toBeInTheDocument()
    })
  })

  it('shows the available info when released and editable', () => {
    renderApiCallsTab({ apiCalls: [API_CALL], isDatasourceReleased: true })

    expect(screen.getByText('availableInfo')).toBeInTheDocument()
  })
})
