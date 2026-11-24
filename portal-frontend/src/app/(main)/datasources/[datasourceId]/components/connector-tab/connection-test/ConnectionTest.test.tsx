import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useForm, UseFormReturn } from 'react-hook-form'
import { describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { apiRequest } from '@/app/services/api/request/apiRequest'
import { Form } from '@/components/ui/form'
import { EMPTY_PAGINATION, SECRET_PLACEHOLDER } from '@/const/connectors'
import { ConnectionTestResult } from '@/types/connectionTest'
import { ConnectorFormToApiSchema, ConnectorType } from '@/types/connectors'
import { DatasourceFormDraft } from '@/types/datasources'

import { ConnectionTest } from './ConnectionTest'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: Record<string, unknown>) =>
    values ? `${key}:${Object.values(values).join(',')}` : key,
}))

vi.mock('@/app/services/api/request/apiRequest', () => ({
  apiRequest: vi.fn(),
}))

const mockApiRequest = vi.mocked(apiRequest)

const DATASOURCE_ID = 'ds-1'

const SQL_CONFIGURATION = {
  driver: 'postgres',
  dsn: 'postgres://db.example.org:5432/city',
  table: 'measurements',
  columns: 'id,value',
  where: '',
  user: 'test.user1',
  password: 'secret',
}

const MQTT_CONFIGURATION = {
  urls: 'mqtt://broker.example.org:1883',
  topics: 'sensors',
  qos: '1',
  protocol_version: '3',
  connect_timeout: '',
  keepalive: '',
  tls: false,
  user: '',
  password: '',
}

const HTTP_CONFIGURATION = {
  baseUrl: 'https://api.example.org',
  authentication: { type: 'NONE', username: '', password: '' },
  apiCalls: [
    {
      name: 'Get all stations',
      method: 'GET',
      path: '/stations',
      queryParameters: [],
      headers: [],
      body: '',
      pagination: EMPTY_PAGINATION,
    },
  ],
}

const CONFIGURATIONS: Record<ConnectorType, Record<string, unknown>> = {
  SQL: SQL_CONFIGURATION,
  MQTT: MQTT_CONFIGURATION,
  HTTP: HTTP_CONFIGURATION,
}

const testResult = (overrides: Partial<ConnectionTestResult> = {}): ConnectionTestResult => ({
  success: true,
  reason: null,
  message: null,
  preview: null,
  previewTruncated: false,
  rowCount: null,
  httpStatus: null,
  ...overrides,
})

interface RenderOptions {
  connectorType?: ConnectorType
  configuration?: Record<string, unknown>
  isConnectorComplete?: boolean
  isConnectorChanged?: boolean
  queryClient?: QueryClient
  datasourceId?: string
}

const renderConnectionTest = (options: RenderOptions = {}) => {
  const {
    connectorType = 'SQL',
    isConnectorComplete = true,
    isConnectorChanged = false,
    queryClient = new QueryClient(),
    datasourceId = DATASOURCE_ID,
  } = options
  const configuration = options.configuration ?? CONFIGURATIONS[connectorType]
  let capturedForm: UseFormReturn<DatasourceFormDraft>

  const Wrapper = () => {
    const form = useForm<DatasourceFormDraft>({
      defaultValues: {
        id: DATASOURCE_ID,
        name: 'Test data source',
        description: 'Test description',
        dataSourceStatus: 'DRAFT',
        dataStructureVersionId: null,
        connectorType,
        configuration,
      },
    })
    capturedForm = form

    return (
      <Form {...form}>
        <span data-testid="isDirty">{String(form.formState.isDirty)}</span>
        <ConnectionTest
          form={form}
          datasourceId={datasourceId}
          isConnectorComplete={isConnectorComplete}
          isConnectorChanged={isConnectorChanged}
        />
      </Form>
    )
  }

  const view = render(
    <QueryClientProvider client={queryClient}>
      <Wrapper />
    </QueryClientProvider>,
  )
  return { ...view, form: capturedForm! }
}

const clickTest = (name = 'button') => fireEvent.click(screen.getByRole('button', { name }))

const deferredResult = () => {
  let resolve: (value: { data: ConnectionTestResult }) => void = () => {}
  const promise = new Promise<{ data: ConnectionTestResult }>(onResolve => {
    resolve = onResolve
  })
  return { promise, resolve }
}

describe('ConnectionTest', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('disables the button and shows a hint while the connector is incomplete', () => {
    renderConnectionTest({ isConnectorComplete: false })

    expect(screen.getByText('title')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    expect(screen.getByText('incompleteHint')).toBeInTheDocument()
  })

  it('enables the button without a hint when the connector is complete', () => {
    renderConnectionTest()

    expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
    expect(screen.queryByText('incompleteHint')).not.toBeInTheDocument()
  })

  it('disables the button and shows the invalid hint when the values give no valid request', () => {
    const apiCalls = [{ ...HTTP_CONFIGURATION.apiCalls[0], path: 'stations' }]
    renderConnectionTest({ connectorType: 'HTTP', configuration: { ...HTTP_CONFIGURATION, apiCalls } })

    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    expect(screen.getByText('invalidHint')).toBeInTheDocument()
    expect(screen.queryByText('incompleteHint')).not.toBeInTheDocument()
  })

  it.each([
    ['no API call', []],
    ['an API call without a name', [{ ...HTTP_CONFIGURATION.apiCalls[0], name: '' }]],
    ['an API call without a path', [{ ...HTTP_CONFIGURATION.apiCalls[0], path: '' }]],
  ])('disables the button and shows the HTTP hint for HTTP with %s', (_, apiCalls) => {
    renderConnectionTest({ connectorType: 'HTTP', configuration: { ...HTTP_CONFIGURATION, apiCalls } })

    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    expect(screen.getByText('httpIncompleteHint')).toBeInTheDocument()
    expect(screen.queryByText('invalidHint')).not.toBeInTheDocument()
  })

  it('names the missing Content-Type header when it is the only gap', () => {
    const apiCalls = [{ ...HTTP_CONFIGURATION.apiCalls[0], method: 'POST', body: '{}' }]
    renderConnectionTest({ connectorType: 'HTTP', configuration: { ...HTTP_CONFIGURATION, apiCalls } })

    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    expect(screen.getByText('contentTypeMissingHint')).toBeInTheDocument()
    expect(screen.queryByText('httpIncompleteHint')).not.toBeInTheDocument()
  })

  it('shows the HTTP hint when the connector also has a gap besides the missing Content-Type header', () => {
    const apiCalls = [{ ...HTTP_CONFIGURATION.apiCalls[0], method: 'POST', body: '{}' }]
    renderConnectionTest({
      connectorType: 'HTTP',
      configuration: { ...HTTP_CONFIGURATION, apiCalls },
      isConnectorComplete: false,
    })

    expect(screen.getByText('httpIncompleteHint')).toBeInTheDocument()
    expect(screen.queryByText('contentTypeMissingHint')).not.toBeInTheDocument()
  })

  it('shows the HTTP hint for an incomplete HTTP connector', () => {
    renderConnectionTest({ connectorType: 'HTTP', isConnectorComplete: false })

    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    expect(screen.getByText('httpIncompleteHint')).toBeInTheDocument()
    expect(screen.queryByText('incompleteHint')).not.toBeInTheDocument()
  })

  it('shows a spinner and disables the button while the test runs', async () => {
    mockApiRequest.mockReturnValue(new Promise(() => {}))
    renderConnectionTest()

    clickTest()

    expect(await screen.findByText('connecting')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('connecting')
    expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
  })

  describe('successful test', () => {
    it('shows the SQL preview as CSV and offers to test again', async () => {
      const preview = 'id,value\n1,20.5\n2,21.0'
      mockApiRequest.mockResolvedValue({ data: testResult({ preview, rowCount: 2 }) })
      const { container } = renderConnectionTest()

      clickTest()

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(container.querySelector('pre')?.textContent).toBe(preview)
      expect(screen.getByRole('button', { name: 'testAgain' })).toBeEnabled()
    })

    it('shows the pretty-printed body', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult({ preview: '{"id":1}', httpStatus: 200 }) })
      const { container } = renderConnectionTest({ connectorType: 'HTTP' })

      clickTest()

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(container.querySelector('pre')?.textContent).toBe('{\n  "id": 1\n}')
    })

    it('names the tested API call with its method and HTTP status', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult({ httpStatus: 204 }) })
      renderConnectionTest({ connectorType: 'HTTP' })

      clickTest()

      const outcome = (await screen.findByText('success')).closest('p')
      expect(outcome).toHaveTextContent('GET')
      expect(outcome).toHaveTextContent('Get all stations')
      expect(outcome).toHaveTextContent('204')
    })

    it('shows no preview for MQTT', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const { container } = renderConnectionTest({ connectorType: 'MQTT' })

      clickTest()

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(container.querySelector('pre')).not.toBeInTheDocument()
      expect(screen.queryByText(/httpStatus/)).not.toBeInTheDocument()
    })

    it('shows a hint instead of the truncation marker for a truncated preview', async () => {
      const preview = 'id,value\n1,20.5\n[truncated]'
      mockApiRequest.mockResolvedValue({ data: testResult({ preview, previewTruncated: true }) })
      const { container } = renderConnectionTest()

      clickTest()

      expect(await screen.findByText('previewTruncated')).toBeInTheDocument()
      expect(container.querySelector('pre')?.textContent).toBe('id,value\n1,20.5')
      expect(screen.queryByText(/\[truncated\]/)).not.toBeInTheDocument()
    })
  })

  describe('failed test', () => {
    it('shows the cause and the message', async () => {
      const message = 'FATAL: password authentication failed'
      mockApiRequest.mockResolvedValue({ data: testResult({ success: false, reason: 'SOURCE_ERROR', message }) })
      renderConnectionTest()

      clickTest()

      expect(await screen.findByText('failure')).toBeInTheDocument()
      expect(screen.getByText('cause causes.SOURCE_ERROR')).toBeInTheDocument()
      expect(screen.getByText(`details ${message}`)).toBeInTheDocument()
    })

    it('shows only the error for HTTP', async () => {
      mockApiRequest.mockResolvedValue({
        data: testResult({
          success: false,
          reason: 'SOURCE_ERROR',
          message: 'HTTP 500',
          preview: '{"error":"down"}',
          previewTruncated: true,
          httpStatus: 500,
        }),
      })
      const { container } = renderConnectionTest({ connectorType: 'HTTP' })

      clickTest()

      expect(await screen.findByText('failure')).toBeInTheDocument()
      expect(screen.getByText('cause causes.SOURCE_ERROR')).toBeInTheDocument()
      expect(screen.getByText('details HTTP 500')).toBeInTheDocument()
      expect(screen.getByText('failure').closest('p')).toHaveTextContent('500')
      expect(container.querySelector('pre')).not.toBeInTheDocument()
      expect(screen.queryByText('previewTruncated')).not.toBeInTheDocument()
    })

    it.each(['GET', 'POST', 'PUT', 'PATCH', 'DELETE'])('allows the test for an API call with %s', method => {
      const configuration = { ...HTTP_CONFIGURATION, apiCalls: [{ ...HTTP_CONFIGURATION.apiCalls[0], method }] }
      renderConnectionTest({ connectorType: 'HTTP', configuration })

      expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
    })

    it('shows the unknown cause for a reason without text', async () => {
      const result = { ...testResult({ success: false, message: 'Detail' }), reason: 'NEW_REASON' }
      mockApiRequest.mockResolvedValue({ data: result })
      renderConnectionTest()

      clickTest()

      expect(await screen.findByText('cause causes.UNKNOWN')).toBeInTheDocument()
    })
  })

  describe('error response', () => {
    it('shows the cause, the detail and the field error messages for a validation error', async () => {
      mockApiRequest.mockRejectedValue(
        mockApiError(400, 'Input validation failed', 'urn:civitas:error:VALIDATION_FAILED', {
          fieldErrors: [{ field: 'connector.table', message: 'must not be blank' }],
        }),
      )
      renderConnectionTest()

      clickTest()

      expect(await screen.findByText('failure')).toBeInTheDocument()
      expect(screen.getByText('cause causes.VALIDATION_FAILED')).toBeInTheDocument()
      expect(screen.getByText('details Input validation failed must not be blank')).toBeInTheDocument()
    })

    it.each([
      [403, 'FORBIDDEN'],
      [404, 'NOT_FOUND'],
      [429, 'TOO_MANY_REQUESTS'],
      [502, 'EXTERNAL_SYSTEM_ERROR'],
      [504, 'EXTERNAL_SYSTEM_TIMEOUT'],
    ])('shows the cause and the detail for status %i', async (status, code) => {
      mockApiRequest.mockRejectedValue(mockApiError(status, `Detail ${status}`, `urn:civitas:error:${code}`))
      renderConnectionTest()

      clickTest()

      expect(await screen.findByText(`cause causes.${code}`)).toBeInTheDocument()
      expect(screen.getByText(`details Detail ${status}`)).toBeInTheDocument()
    })

    it('shows the unknown cause for a code without text', async () => {
      mockApiRequest.mockRejectedValue(mockApiError(500, 'Detail', 'urn:civitas:error:INTERNAL_ERROR'))
      renderConnectionTest()

      clickTest()

      expect(await screen.findByText('cause causes.UNKNOWN')).toBeInTheDocument()
    })
  })

  it('tests again with the current values', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    const { form } = renderConnectionTest()

    clickTest()
    await screen.findByText('success')
    act(() => form.setValue('configuration.table', 'other_table'))
    clickTest()

    await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(2))
    expect(mockApiRequest.mock.calls[1][0].data).toEqual({
      connector: ConnectorFormToApiSchema.parse({
        connectorType: 'SQL',
        configuration: { ...SQL_CONFIGURATION, table: 'other_table' },
      }),
    })
  })

  it('tests again with the same values and shows the new result', async () => {
    mockApiRequest
      .mockResolvedValueOnce({ data: testResult() })
      .mockResolvedValueOnce({ data: testResult({ success: false, reason: 'TIMEOUT' }) })
    renderConnectionTest()

    clickTest()
    await screen.findByText('success')
    clickTest('testAgain')

    expect(await screen.findByText('failure')).toBeInTheDocument()
    expect(mockApiRequest).toHaveBeenCalledTimes(2)
    expect(mockApiRequest.mock.calls[1][0].data).toEqual(mockApiRequest.mock.calls[0][0].data)
  })

  describe('after the connector tab is opened again', () => {
    it('shows the result of the last test', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const queryClient = new QueryClient()
      const { unmount } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('success')
      unmount()
      renderConnectionTest({ queryClient })

      expect(screen.getByText('success')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'testAgain' })).toBeEnabled()
    })

    it('shows a running test and disables the button', async () => {
      mockApiRequest.mockReturnValue(new Promise(() => {}))
      const queryClient = new QueryClient()
      const { unmount } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('connecting')
      unmount()
      renderConnectionTest({ queryClient })

      expect(screen.getByText('connecting')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    })

    it('shows the result of a test that finishes after the tab is opened again', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValue(promise)
      const queryClient = new QueryClient()
      const { unmount } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('connecting')
      unmount()
      renderConnectionTest({ queryClient })
      act(() => resolve({ data: testResult() }))

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'testAgain' })).toBeEnabled()
    })
  })

  it('does not show a running test of another data source', async () => {
    mockApiRequest.mockReturnValue(new Promise(() => {}))
    const queryClient = new QueryClient()
    const { unmount } = renderConnectionTest({ queryClient })

    clickTest()
    await screen.findByText('connecting')
    unmount()
    renderConnectionTest({ queryClient, datasourceId: 'ds-2' })

    expect(screen.queryByText('connecting')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
  })

  it('hides the result when a connector field changes', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    const { form } = renderConnectionTest()

    clickTest()
    await screen.findByText('success')
    act(() => form.setValue('configuration.table', 'other_table'))

    await waitFor(() => expect(screen.queryByText('success')).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
  })

  it('does not show the result again when a changed field is changed back', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    const { form } = renderConnectionTest()

    clickTest()
    await screen.findByText('success')
    act(() => form.setValue('configuration.table', 'other_table'))
    await waitFor(() => expect(screen.queryByText('success')).not.toBeInTheDocument())
    act(() => form.setValue('configuration.table', SQL_CONFIGURATION.table))

    expect(screen.queryByText('success')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
  })

  describe('field change while a test runs', () => {
    it('discards the running test and enables the button when it settles', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValue(promise)
      const queryClient = new QueryClient()
      const { form } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('connecting')
      act(() => form.setValue('configuration.table', 'other_table'))

      expect(screen.getByText('outdatedPending')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()

      act(() => resolve({ data: testResult() }))

      await waitFor(() => expect(screen.queryByText('outdatedPending')).not.toBeInTheDocument())
      expect(screen.queryByText('success')).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
      expect(queryClient.getMutationCache().getAll()).toHaveLength(0)
    })

    it('shows no result when the field is changed back before the test settles', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValue(promise)
      const queryClient = new QueryClient()
      const { form } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('connecting')
      act(() => form.setValue('configuration.table', 'other_table'))
      act(() => form.setValue('configuration.table', SQL_CONFIGURATION.table))
      act(() => resolve({ data: testResult() }))

      await waitFor(() => expect(screen.getByRole('button', { name: 'button' })).toBeEnabled())
      expect(screen.queryByText('success')).not.toBeInTheDocument()
      expect(queryClient.getMutationCache().getAll()).toHaveLength(0)
    })

    it('shows no result of a repeated test after the earlier test was removed from the cache', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockResolvedValueOnce({ data: testResult() }).mockReturnValueOnce(promise)
      const queryClient = new QueryClient()
      const { form } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('success')
      clickTest('testAgain')
      await screen.findByText('connecting')
      const cache = queryClient.getMutationCache()
      act(() => cache.remove(cache.getAll()[0]))
      act(() => form.setValue('configuration.table', 'other_table'))
      act(() => form.setValue('configuration.table', SQL_CONFIGURATION.table))

      expect(screen.getByText('outdatedPending')).toBeInTheDocument()

      act(() => resolve({ data: testResult() }))

      await waitFor(() => expect(screen.getByRole('button', { name: 'button' })).toBeEnabled())
      expect(screen.queryByText('success')).not.toBeInTheDocument()
    })

    it('shows the outdated text when the field changed while the tab was closed', async () => {
      mockApiRequest.mockReturnValue(new Promise(() => {}))
      const queryClient = new QueryClient()
      const { unmount } = renderConnectionTest({ queryClient })

      clickTest()
      await screen.findByText('connecting')
      unmount()
      renderConnectionTest({ queryClient, configuration: { ...SQL_CONFIGURATION, table: 'other_table' } })

      expect(screen.getByText('outdatedPending')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    })

    it('sends a new request with the new values after the outdated test settled', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValueOnce(promise).mockResolvedValueOnce({ data: testResult() })
      const { form } = renderConnectionTest()

      clickTest()
      await screen.findByText('connecting')
      act(() => form.setValue('configuration.table', 'other_table'))
      act(() => resolve({ data: testResult() }))
      await waitFor(() => expect(screen.getByRole('button', { name: 'button' })).toBeEnabled())
      clickTest()

      expect(await screen.findByText('success')).toBeInTheDocument()
      expect(mockApiRequest).toHaveBeenCalledTimes(2)
      expect(mockApiRequest.mock.calls[1][0].data).toEqual({
        connector: ConnectorFormToApiSchema.parse({
          connectorType: 'SQL',
          configuration: { ...SQL_CONFIGURATION, table: 'other_table' },
        }),
      })
    })
  })

  describe('masked password', () => {
    const maskedConfiguration = { ...SQL_CONFIGURATION, password: SECRET_PLACEHOLDER }

    it('asks for the password again for a changed connector and sends no request', () => {
      renderConnectionTest({ configuration: maskedConfiguration, isConnectorChanged: true })

      clickTest()

      expect(screen.getByText('reenterSecrets')).toBeInTheDocument()
      expect(mockApiRequest).not.toHaveBeenCalled()
    })

    it('hides the hint when a password is typed', async () => {
      const { form } = renderConnectionTest({ configuration: maskedConfiguration, isConnectorChanged: true })

      clickTest()
      act(() => form.setValue('configuration.password', 'new-secret'))

      await waitFor(() => expect(screen.queryByText('reenterSecrets')).not.toBeInTheDocument())
    })

    it('does not show the result of the stored password after a new password is saved', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const { form } = renderConnectionTest({ configuration: maskedConfiguration })

      clickTest()
      await screen.findByText('success')
      act(() => form.setValue('configuration.password', 'new-secret'))
      await waitFor(() => expect(screen.queryByText('success')).not.toBeInTheDocument())
      act(() => form.setValue('configuration.password', SECRET_PLACEHOLDER))

      expect(screen.queryByText('success')).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'button' })).toBeEnabled()
    })

    it('does not show the hint again when the password is changed back', async () => {
      const { form } = renderConnectionTest({ configuration: maskedConfiguration, isConnectorChanged: true })

      clickTest()
      expect(screen.getByText('reenterSecrets')).toBeInTheDocument()
      act(() => form.setValue('configuration.password', 'new-secret'))
      await waitFor(() => expect(screen.queryByText('reenterSecrets')).not.toBeInTheDocument())
      act(() => form.setValue('configuration.password', SECRET_PLACEHOLDER))

      expect(screen.queryByText('reenterSecrets')).not.toBeInTheDocument()
    })

    it('shows no result when the password is changed and set back to the masked value during the test', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValue(promise)
      const { form } = renderConnectionTest({ configuration: maskedConfiguration })

      clickTest()
      await screen.findByText('connecting')
      act(() => form.setValue('configuration.password', 'new-secret'))
      act(() => form.setValue('configuration.password', SECRET_PLACEHOLDER))
      act(() => resolve({ data: testResult() }))

      await waitFor(() => expect(screen.getByRole('button', { name: 'button' })).toBeEnabled())
      expect(screen.queryByText('success')).not.toBeInTheDocument()
    })

    it('shows no result after a new password is saved during the test', async () => {
      const { promise, resolve } = deferredResult()
      mockApiRequest.mockReturnValue(promise)
      const queryClient = new QueryClient()
      const { form, unmount } = renderConnectionTest({ queryClient, configuration: maskedConfiguration })

      clickTest()
      await screen.findByText('connecting')
      act(() => form.setValue('configuration.password', 'new-secret'))
      await screen.findByText('outdatedPending')
      unmount()
      renderConnectionTest({ queryClient, configuration: maskedConfiguration })
      act(() => resolve({ data: testResult() }))

      await waitFor(() => expect(screen.getByRole('button', { name: 'button' })).toBeEnabled())
      expect(screen.queryByText('success')).not.toBeInTheDocument()
    })

    it('sends the request for an unchanged connector', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      renderConnectionTest({ configuration: maskedConfiguration })

      clickTest()

      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
      expect(screen.queryByText('reenterSecrets')).not.toBeInTheDocument()
    })
  })

  it('sends the connector values and the name of the first API call', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    renderConnectionTest({ connectorType: 'HTTP' })

    clickTest()

    await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
    expect(mockApiRequest).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'POST',
        endpoint: `/datasources/${DATASOURCE_ID}/connection-test`,
        data: {
          connector: ConnectorFormToApiSchema.parse({ connectorType: 'HTTP', configuration: HTTP_CONFIGURATION }),
          apiCall: 'Get all stations',
        },
      }),
    )
  })

  describe('API call menu', () => {
    const withMethod = (method: string) => ({
      ...HTTP_CONFIGURATION,
      apiCalls: [{ ...HTTP_CONFIGURATION.apiCalls[0], method }],
    })

    it('tests the API call chosen in the menu', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP' })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
      expect(screen.getByText('singleApiCall')).toBeInTheDocument()
      await user.click(screen.getByRole('menuitem', { name: /Get all stations/ }))

      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
      expect(mockApiRequest).toHaveBeenCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get all stations' }) }),
      )
    })

    it('tests the second API call when it is chosen in the menu', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const user = userEvent.setup()
      const configuration = {
        ...HTTP_CONFIGURATION,
        apiCalls: [
          HTTP_CONFIGURATION.apiCalls[0],
          { ...HTTP_CONFIGURATION.apiCalls[0], name: 'Get readings', path: '/readings' },
        ],
      }
      renderConnectionTest({ connectorType: 'HTTP', configuration })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
      await user.click(screen.getByRole('menuitem', { name: /Get readings/ }))

      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
      expect(mockApiRequest).toHaveBeenCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get readings' }) }),
      )
    })

    it.each(['PUT', 'PATCH', 'DELETE'])('marks a %s call as changing data', async method => {
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: withMethod(method) })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))

      expect(screen.getByRole('menuitem', { name: new RegExp(method) })).toHaveTextContent('changesData')
    })

    it.each(['GET', 'POST'])('does not mark a %s call as changing data', async method => {
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: withMethod(method) })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))

      expect(screen.getByRole('menuitem', { name: new RegExp(method) })).not.toHaveTextContent('changesData')
    })

    it('offers no menu for a connector without API calls', () => {
      renderConnectionTest()

      expect(screen.queryByRole('button', { name: 'apiCallMenu' })).not.toBeInTheDocument()
    })
  })

  describe('API call that can change data', () => {
    const putConfiguration = {
      ...HTTP_CONFIGURATION,
      apiCalls: [{ ...HTTP_CONFIGURATION.apiCalls[0], name: 'Update station', method: 'PUT' }],
    }

    it('asks for a confirmation and sends no request before it', async () => {
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: putConfiguration })

      await user.click(screen.getByRole('button', { name: 'button' }))

      expect(screen.getByText('dataChanging.title')).toBeInTheDocument()
      expect(screen.getByText('dataChanging.description:PUT')).toBeInTheDocument()
      expect(mockApiRequest).not.toHaveBeenCalled()
    })

    it('sends the request after the confirmation', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: putConfiguration })

      await user.click(screen.getByRole('button', { name: 'button' }))
      await user.click(screen.getByRole('button', { name: 'dataChanging.confirm' }))

      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
      expect(mockApiRequest).toHaveBeenCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Update station' }) }),
      )
    })

    it('keeps the API call of the main button when the confirmation is cancelled', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult() })
      const user = userEvent.setup()
      const configuration = {
        ...HTTP_CONFIGURATION,
        apiCalls: [HTTP_CONFIGURATION.apiCalls[0], putConfiguration.apiCalls[0]],
      }
      renderConnectionTest({ connectorType: 'HTTP', configuration })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
      await user.click(screen.getByRole('menuitem', { name: /Update station/ }))
      await user.click(screen.getByRole('button', { name: 'cancel' }))
      await user.click(screen.getByRole('button', { name: 'button' }))

      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
      expect(mockApiRequest).toHaveBeenCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get all stations' }) }),
      )
    })

    it('sends no request when the confirmation is cancelled', async () => {
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: putConfiguration })

      await user.click(screen.getByRole('button', { name: 'button' }))
      await user.click(screen.getByRole('button', { name: 'cancel' }))

      expect(screen.queryByText('dataChanging.title')).not.toBeInTheDocument()
      expect(mockApiRequest).not.toHaveBeenCalled()
    })
  })

  describe('several API calls', () => {
    const twoCalls = {
      ...HTTP_CONFIGURATION,
      apiCalls: [
        HTTP_CONFIGURATION.apiCalls[0],
        { ...HTTP_CONFIGURATION.apiCalls[0], name: 'Get readings', path: '/readings' },
      ],
    }

    it('shows the result of the API call chosen in the menu and tests it again with the main button', async () => {
      mockApiRequest.mockResolvedValue({ data: testResult({ httpStatus: 200 }) })
      const user = userEvent.setup()
      renderConnectionTest({ connectorType: 'HTTP', configuration: twoCalls })

      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
      await user.click(screen.getByRole('menuitem', { name: /Get readings/ }))

      expect((await screen.findByText('success')).closest('p')).toHaveTextContent('Get readings')
      await user.click(screen.getByRole('button', { name: 'testAgain' }))
      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(2))
      expect(mockApiRequest).toHaveBeenLastCalledWith(
        expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get readings' }) }),
      )
    })

    describe('saved API calls', () => {
      const [stations, readings] = twoCalls.apiCalls
      const alerts = { ...stations, id: 'call-3', name: 'Get alerts', path: '/alerts' }
      const savedCalls = [
        { ...stations, id: 'call-1' },
        { ...readings, id: 'call-2' },
      ]

      const chooseReadingsAndChangeList = async (apiCalls: Record<string, unknown>[]) => {
        mockApiRequest.mockResolvedValue({ data: testResult() })
        const user = userEvent.setup()
        const { form } = renderConnectionTest({
          connectorType: 'HTTP',
          configuration: { ...HTTP_CONFIGURATION, apiCalls: [...savedCalls, alerts] },
        })
        await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
        await user.click(screen.getByRole('menuitem', { name: /Get readings/ }))
        await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(1))
        act(() => form.setValue('configuration.apiCalls', apiCalls))
        await user.click(screen.getByRole('button', { name: /^(button|testAgain)$/ }))
        await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(2))
      }

      it('keeps the chosen API call when an API call is added before it', async () => {
        await chooseReadingsAndChangeList([{ ...alerts, id: 'call-4', name: 'Get forecast' }, ...savedCalls])

        expect(mockApiRequest).toHaveBeenLastCalledWith(
          expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get readings' }) }),
        )
      })

      it('tests the first API call when the chosen one is deleted', async () => {
        await chooseReadingsAndChangeList([savedCalls[0], alerts])

        expect(mockApiRequest).toHaveBeenLastCalledWith(
          expect.objectContaining({ data: expect.objectContaining({ apiCall: 'Get all stations' }) }),
        )
      })
    })

    it('blocks the test of an API call whose name another API call has', () => {
      const configuration = { ...HTTP_CONFIGURATION, apiCalls: [twoCalls.apiCalls[0], twoCalls.apiCalls[0]] }
      renderConnectionTest({ connectorType: 'HTTP', configuration })

      expect(screen.getByRole('button', { name: 'button' })).toBeDisabled()
    })

    it('keeps the result of one API call when another one is tested', async () => {
      const queryClient = new QueryClient()
      mockApiRequest.mockResolvedValueOnce({ data: testResult({ preview: '{"first":1}' }) })
      mockApiRequest.mockResolvedValueOnce({ data: testResult({ preview: '{"second":2}' }) })
      const user = userEvent.setup()
      const { unmount } = renderConnectionTest({ connectorType: 'HTTP', configuration: twoCalls, queryClient })

      await user.click(screen.getByRole('button', { name: 'button' }))
      await screen.findByText('success')
      await user.click(screen.getByRole('button', { name: 'apiCallMenu' }))
      await user.click(screen.getByRole('menuitem', { name: /Get readings/ }))
      await waitFor(() => expect(mockApiRequest).toHaveBeenCalledTimes(2))
      unmount()

      const { container } = renderConnectionTest({ connectorType: 'HTTP', configuration: twoCalls, queryClient })

      expect((await screen.findByText('success')).closest('p')).toHaveTextContent('Get all stations')
      expect(container.querySelector('pre')?.textContent).toContain('"first": 1')
    })
  })

  it('shows no API call in the result of a connector without API calls', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    renderConnectionTest({ connectorType: 'MQTT' })

    clickTest()

    expect((await screen.findByText('success')).closest('p')).toHaveTextContent(/^success$/)
  })

  it('keeps the form clean after a test', async () => {
    mockApiRequest.mockResolvedValue({ data: testResult() })
    renderConnectionTest()
    expect(screen.getByTestId('isDirty')).toHaveTextContent('false')

    clickTest()
    await screen.findByText('success')

    expect(screen.getByTestId('isDirty')).toHaveTextContent('false')
  })
})
